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
