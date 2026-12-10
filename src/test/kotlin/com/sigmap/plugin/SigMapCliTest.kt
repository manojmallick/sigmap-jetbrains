package com.sigmap.plugin

import com.google.gson.JsonParser
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SigMapCliTest {

    @Test
    fun testBuildArgsPreservesCliArguments() {
        assertEquals(listOf("review-pr", "--json", "--base", "origin/main"), SigMapCli.buildArgs(listOf("review-pr", "--json", "--base", "origin/main")))
    }

    @Test
    fun testReviewArgsCoverWorkingTreeStagedAndBranchScopes() {
        assertEquals(listOf("review-pr", "--json", "--worktree"), SigMapCli.reviewArgs(ReviewMode.WORKTREE))
        assertEquals(listOf("review-pr", "--json", "--staged"), SigMapCli.reviewArgs(ReviewMode.STAGED))
        assertEquals(
            listOf("review-pr", "--json", "--base", "origin/main"),
            SigMapCli.reviewArgs(ReviewMode.BRANCH, " origin/main "),
        )
        assertEquals(listOf("review-pr", "--json"), SigMapCli.reviewArgs(ReviewMode.BRANCH))
    }

    @Test
    fun testParseJsonHandlesBomAndMalformedOutput() {
        assertEquals(true, SigMapCli.parseJson("\uFEFF{\"ok\":true}")!!.asJsonObject.get("ok").asBoolean)
        assertNull(SigMapCli.parseJson("not-json"))
        assertNull(SigMapCli.parseJson(""))
    }

    @Test
    fun testParseVersion() {
        assertEquals("8.89.0", SigMapCli.parseVersion("SigMap v8.89.0\n"))
        assertEquals(false, SigMapCli.isSupportedVersion("8.89.0"))
        assertEquals(true, SigMapCli.isSupportedVersion("8.90.0"))
        assertEquals(true, SigMapCli.isSupportedVersion("8.91.1"))
        assertEquals(false, SigMapCli.isSupportedVersion("8.90.0-beta.1"))
    }

    @Test
    fun testDoctorChecksAndReviewFindings() {
        val doctor = JsonParser.parseString("""{"checks":[{"id":"index","label":"Index","status":"warn","detail":"stale","fix":"regenerate"}]}""")
        assertEquals(DoctorCheck("index", "Index", "warn", "stale", "regenerate"), SigMapCli.doctorChecks(doctor).single())

        val review = JsonParser.parseString("""{"findings":[{"type":"missing-tests","file":"src/a.js","severity":"warn"}]}""")
        assertEquals(ReviewFinding("missing-tests", "src/a.js", "warn", "missing-tests"), SigMapCli.reviewFindings(review).single())
    }

    @Test
    fun testArchitectureModules() {
        val wiki = JsonParser.parseString("""{"modules":[{"name":"src","files":5,"tokens":100,"keyFiles":["src/a.kt"]}]}""")
        assertEquals(ArchitectureModule("src", 5, 100, listOf("src/a.kt")), SigMapCli.architectureModules(wiki).single())
        assertEquals(emptyList(), SigMapCli.architectureModules(null))
    }

    @Test
    fun testVerificationIssuesSupportPlanAndAnswerReports() {
        val plan = JsonParser.parseString("""{"issues":[{"type":"missing-file","ref":"src/missing.kt","line":4,"severity":"error"}]}""")
        assertEquals(
            VerificationIssue("missing-file", "error", 4, "missing-file: src/missing.kt", "src/missing.kt", ""),
            SigMapCli.verificationIssues(plan).single(),
        )

        val answer = JsonParser.parseString("""{"issues":[{"type":"fake-symbol","value":"ghost","location":"L8","confidence":"medium","message":"Symbol not found","suggestion":"Try realSymbol"}]}""")
        assertEquals(
            VerificationIssue("fake-symbol", "warning", 8, "Symbol not found", "ghost", "Try realSymbol"),
            SigMapCli.verificationIssues(answer).single(),
        )
        assertEquals(emptyList(), SigMapCli.verificationIssues(null))
    }
}
