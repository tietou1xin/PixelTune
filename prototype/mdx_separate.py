"""MDX-Net ONNX 分离（UVR 官方预处理的最小实现）。

用法：
  python3 mdx_separate.py <stereo.wav> <model.onnx> <out_dir>
输出 out_dir/vocals.wav 与 out_dir/accompaniment.wav（单声道 44.1k 保留原采样率）
"""
from __future__ import annotations

import os
import sys
import time

import numpy as np
import onnxruntime as ort
import soundfile as sf

SR = 44100
N_FFT = 7680
HOP = 1024
DIM_F = 3072
CHUNK = 256
COMPENSATE = 1.009


def stft_complex(x: np.ndarray) -> np.ndarray:
    """(frames, 3841) 复谱。center=True、reflect pad，与 UVR 对齐。"""
    pad = N_FFT // 2
    xp = np.pad(x, (pad, pad), mode="reflect")
    frames = 1 + (len(xp) - N_FFT) // HOP
    win = np.hanning(N_FFT).astype(np.float32)
    out = np.empty((frames, N_FFT // 2 + 1), dtype=np.complex64)
    idx = np.arange(frames) * HOP
    for i in range(0, frames, 64):
        seg = xp[idx[i:i + 64, None] + np.arange(N_FFT)]
        out[i:i + 64] = np.fft.fft(seg * win, axis=1)[:, : N_FFT // 2 + 1]
    return out


def istft(spec: np.ndarray, n: int) -> np.ndarray:
    pad = N_FFT // 2
    full = np.zeros((spec.shape[0], N_FFT // 2 + 1), dtype=np.complex64)
    full[:, :DIM_F] = spec
    win = np.hanning(N_FFT).astype(np.float32)
    out = np.zeros(n + 2 * pad, dtype=np.float32)
    norm = np.zeros_like(out)
    for t in range(spec.shape[0]):
        frame = np.fft.ifft(full[t]).real.astype(np.float32) * win
        s = t * HOP
        end = min(s + N_FFT, len(out))
        out[s:end] += frame[: end - s]
        norm[s:end] += win[: end - s] ** 2
    return (out / np.maximum(norm, 1e-8))[pad:pad + n]


def separate(wav: str, model_path: str, out_dir: str) -> dict:
    x, sr = sf.read(wav, dtype="float32")
    assert sr == SR, f"需要 44.1kHz，实际 {sr}"
    if x.ndim == 1:
        x = np.stack([x, x], axis=1)
    L, R = x[:, 0], x[:, 1]
    t0 = time.time()
    sl, sr_ = stft_complex(L), stft_complex(R)
    print(f"STFT {sl.shape} in {time.time() - t0:.1f}s")

    frames = sl.shape[0]
    vocal_l = np.zeros((frames, DIM_F), dtype=np.complex64)
    vocal_r = np.zeros_like(vocal_l)

    sess = ort.InferenceSession(model_path, providers=["CPUExecutionProvider"])
    step = CHUNK  # 不重叠，先跑通；后续可加 50% 重叠
    t0 = time.time()
    for start in range(0, frames, step):
        end = min(start + CHUNK, frames)
        block = np.stack([
            sl[start:end, :DIM_F].real, sl[start:end, :DIM_F].imag,
            sr_[start:end, :DIM_F].real, sr_[start:end, :DIM_F].imag,
        ], axis=0).astype(np.float32)
        # UVR 的归一化：按当前块做零均值单位方差
        mean = block.mean()
        std = block.std() + 1e-6
        block = (block - mean) / std
        out = sess.run(None, {"input": block[None]})[0][0]
        vocal_l[start:end] = out[0] + 1j * out[1]
        vocal_r[start:end] = out[2] + 1j * out[3]
    print(f"ONNX 推理 {time.time() - t0:.1f}s")

    os.makedirs(out_dir, exist_ok=True)
    n = len(L)
    yl = istft(vocal_l, n)
    yr = istft(vocal_r, n)
    vocals = (yl + yr) / 2
    acc_l = istft(sl[:, :DIM_F], n) - COMPENSATE * yl
    acc_r = istft(sr_[:, :DIM_F], n) - COMPENSATE * yr
    acc = (acc_l + acc_r) / 2

    sf.write(os.path.join(out_dir, "vocals.wav"), vocals, SR)
    sf.write(os.path.join(out_dir, "accompaniment.wav"), acc, SR)
    print("wrote", out_dir)
    return {"vocals": vocals, "accompaniment": acc}


if __name__ == "__main__":
    separate(sys.argv[1], sys.argv[2], sys.argv[3])
