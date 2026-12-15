package com.pixeltune.app

import com.pixeltune.app.data.RepoScoreLibraryClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** GitHub/Gitee 仓库解析：纯函数测试，不联网。 */
class RepoScoreLibraryClientTest {

    @Test
    fun `parses repo specs`() {
        val a = RepoScoreLibraryClient.parseRepo("Defiance99/midi-catalog")
        assertEquals("Defiance99", a?.owner)
        assertEquals("midi-catalog", a?.name)
        assertEquals(RepoScoreLibraryClient.Host.GITHUB, a?.host)

        val b = RepoScoreLibraryClient.parseRepo("https://gitee.com/foo/bar")
        assertEquals(RepoScoreLibraryClient.Host.GITEE, b?.host)
        assertEquals("foo", b?.owner)
        assertEquals("bar", b?.name)

        val c = RepoScoreLibraryClient.parseRepo("https://github.com/foo/bar/tree/dev")
        assertEquals("dev", c?.branch)

        val d = RepoScoreLibraryClient.parseRepo("github.com/foo/bar@release")
        assertEquals("release", d?.branch)

        // 不支持的站点不应被误当成 GitHub
        assertEquals(null, RepoScoreLibraryClient.parseRepo("https://gitlab.com/foo/bar"))
        assertEquals(null, RepoScoreLibraryClient.parseRepo("https://example.com/foo/bar"))
        assertEquals(null, RepoScoreLibraryClient.parseRepo("not a repo"))
    }

    @Test
    fun `validates repo spec with friendly reason`() {
        assertEquals(null, RepoScoreLibraryClient.validateRepoSpec("owner/repo"))
        assertEquals(null, RepoScoreLibraryClient.validateRepoSpec("https://github.com/owner/repo"))
        assertTrue(RepoScoreLibraryClient.validateRepoSpec("").isNullOrBlank().not())
        assertTrue(RepoScoreLibraryClient.validateRepoSpec("https://gitlab.com/a/b")!!.contains("GitHub"))
        assertTrue(RepoScoreLibraryClient.validateRepoSpec("foo")!!.contains("格式"))
    }

    @Test
    fun `default presets have license labels`() {
        val presets = com.pixeltune.app.data.ScoreLibraryConfig.PRESET_REPOS
        assertTrue(presets.size >= 4)
        presets.forEach { spec ->
            assertTrue("缺少许可证标签: $spec", !com.pixeltune.app.data.ScoreLibraryConfig.PRESET_LICENSE[spec].isNullOrBlank())
            assertTrue("无法解析: $spec", RepoScoreLibraryClient.parseRepo(spec) != null)
        }
        // 最早的 4 个仓库也要在预设里（含 Gitee）
        assertTrue(presets.contains("Defiance99/midi-catalog"))
        assertTrue(presets.contains("https://gitee.com/Rsslosc/simple-staff"))
    }

    @Test
    fun `gitee search parses fields and owner repo`() {
        val body = """
            {"hits":{"hits":[
              {"fields":{"url":["https://gitee.com/owner/repo"],"description":["a midi collection"],
                "license":["MIT"],"count.star":[12],"title":["X/owner"]}},
              {"fields":{"url":["https://gitee.com/other/musicxml-dataset"],"description":["no license info"],
                "count.star":[3]}}
            ]}}
        """.trimIndent()
        val items = com.pixeltune.app.data.GiteeRepoSearchClient.parseHits(body)
        assertEquals(2, items.size)
        assertEquals("owner/repo", items[0].fullName)
        assertEquals("MIT", items[0].license)
        assertEquals(12, items[0].stars)
        assertEquals("Gitee", items[0].source)
        assertEquals("未声明", items[1].license)
        assertEquals("other/musicxml-dataset", items[1].fullName)
    }

    @Test
    fun `github search parses MIT candidates and filters libraries`() {
        val body = """
            {"items":[
              {"full_name":"a/midi-songs","description":"A collection of MIDI files","license":{"spdx_id":"MIT"},
               "stargazers_count":50,"size":1000,"default_branch":"main","archived":false},
              {"full_name":"b/midi-parser","description":"A MIDI parser library","license":{"spdx_id":"MIT"},
               "stargazers_count":500,"size":100,"default_branch":"main","archived":false},
              {"full_name":"c/other","description":"MIT? no","license":{"spdx_id":"Apache-2.0"},
               "stargazers_count":999,"size":100,"default_branch":"main","archived":false},
              {"full_name":"d/archived","description":"midi songs dataset","license":{"spdx_id":"MIT"},
               "stargazers_count":100,"size":100,"default_branch":"main","archived":true}
            ]}
        """.trimIndent()
        val items = com.pixeltune.app.data.GitHubRepoSearchClient.parseItems(body)
        assertEquals(listOf("a/midi-songs", "b/midi-parser", "c/other"), items.map { it.fullName })
        assertEquals("Apache-2.0", items[2].license)
        assertEquals(false, com.pixeltune.app.data.GitHubRepoSearchClient.looksLikeLibrary(items[0]))
        assertEquals(true, com.pixeltune.app.data.GitHubRepoSearchClient.looksLikeLibrary(items[1]))
    }

    @Test
    fun `ignores comments and duplicates`() {
        val repos = RepoScoreLibraryClient.parseRepos(
            "# comment\nfoo/bar\nfoo/bar\n\nhttps://github.com/foo/bar"
        )
        assertEquals(1, repos.size)
    }

    @Test
    fun `parses pieces catalog`() {
        val json = """
            {"pieces":[
              {"title":"Prelude","composer":"J. S. Bach","file":"midi/p.mid","license":"Public Domain"},
              {"title":"Copyright Song","composer":"X","file":"midi/x.mid","license":"CC BY-SA 4.0"}
            ]}
        """.trimIndent()
        val map = RepoScoreLibraryClient.parseCatalog(
            json, "catalog.json", setOf("midi/p.mid", "midi/x.mid")
        )
        assertEquals(1, map.size)
        assertEquals("Prelude", map["midi/p.mid"]?.title)
        assertEquals("J. S. Bach", map["midi/p.mid"]?.composer)
    }

    @Test
    fun `parses array catalog relative to catalog dir`() {
        val json = """[{"title":"Aria","composer":"Handel","mid":"aria.mid"}]"""
        val map = RepoScoreLibraryClient.parseCatalog(
            json, "assets/catalog.json", setOf("assets/aria.mid")
        )
        assertEquals("Aria", map["assets/aria.mid"]?.title)
    }

    @Test
    fun `parses gitee tree url with session query`() {
        val repo = RepoScoreLibraryClient.parseRepo(
            "https://gitee.com/Rsslosc/simple-staff/tree/master?svcp_stk=abc"
        )
        assertEquals(RepoScoreLibraryClient.Host.GITEE, repo?.host)
        assertEquals("simple-staff", repo?.name)
        assertEquals("master", repo?.branch)
    }

    @Test
    fun `builds directory tree from entries`() {
        val repo = RepoScoreLibraryClient.Repo(
            RepoScoreLibraryClient.Host.GITEE, "Rsslosc", "simple-staff", "master"
        )
        val tree = RepoScoreLibraryClient.buildTree(
            repo,
            listOf(
                RepoScoreLibraryClient.Entry("001.mid", "Song 1", "", url = "u1", branch = "master"),
                RepoScoreLibraryClient.Entry("sub/002.mid", "Song 2", "X", url = "u2", branch = "master")
            ),
            ""
        )
        assertEquals(2, tree.midiCount)
        assertEquals(1, tree.dirs.size)
        assertEquals("sub", tree.dirs[0].name)
        assertEquals(1, tree.files.size)
        assertEquals("gitee", tree.files[0].hit.repoHost)
    }

    @Test
    fun `pretty title from filename`() {
        assertTrue(RepoScoreLibraryClient.prettyTitle("midi/a-portuguesa.mid") == "A Portuguesa")
        assertTrue(RepoScoreLibraryClient.prettyTitle("midi/BWV772-JohnSankey.mid").contains("BWV772"))
    }
}
