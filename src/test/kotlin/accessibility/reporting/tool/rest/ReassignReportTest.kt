package accessibility.reporting.tool.rest

import accessibility.reporting.tool.*
import accessibility.reporting.tool.assert
import accessibility.reporting.tool.wcag.OrganizationUnit
import accessibility.reporting.tool.wcag.Report
import io.kotest.matchers.shouldBe
import io.ktor.client.request.*
import io.ktor.http.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class ReassignReportTest : TestApi() {
    private val kari = TestUser(name = "Kari Nordmann")
    private val stranger = TestUser(name = "Stranger Strangerson")
    private val admin = TestUser.createAdminUser("some@admin.test", "Admin Adminser")

    private val teamA = createTestOrg("Team A", "team-a@test.nav", kari.email.str())
    private val teamB = createTestOrg("Team B", "team-b@test.nav", kari.email.str())
    private val teamC = createTestOrg("Team C", "team-c@test.nav")

    @BeforeEach
    fun setup() {
        cleanDb()
        listOf(teamA, teamB, teamC).forEach { organizationRepository.upsertOrganizationUnit(it) }
    }

    private fun teamBody(team: OrganizationUnit) =
        """{"team":{"id":"${team.id}","name":"${team.name}","email":"${team.email}"}}"""

    @Test
    fun `member can move report between own teams`() = withTestApi {
        val report = reportRepository.upsertReport(dummyReportV4(orgUnit = teamA, user = stranger))

        client.patchWithJwtUser(kari, "api/reports/${report.reportId}") {
            contentType(ContentType.Application.Json)
            setBody(teamBody(teamB))
        }.status shouldBe HttpStatusCode.OK

        reportRepository.getReport<Report>(report.reportId)!!
            .organizationUnit!!.id shouldBe teamB.id
    }

    @Test
    fun `member cannot move report to a team they are not in`() = withTestApi {
        val report = reportRepository.upsertReport(dummyReportV4(orgUnit = teamA, user = stranger))

        client.patchWithJwtUser(kari, "api/reports/${report.reportId}") {
            contentType(ContentType.Application.Json)
            setBody(teamBody(teamC))
        }.status shouldBe HttpStatusCode.Forbidden
    }

    @Test
    fun `user without write access cannot move report even into own team`() = withTestApi {
        val report = reportRepository.upsertReport(dummyReportV4(orgUnit = teamC, user = stranger))

        client.patchWithJwtUser(kari, "api/reports/${report.reportId}") {
            contentType(ContentType.Application.Json)
            setBody(teamBody(teamB))
        }.status shouldBe HttpStatusCode.Forbidden
    }

    @Test
    fun `member can claim an unassigned report`() = withTestApi {
        val report = reportRepository.upsertReport(dummyReportV4(orgUnit = null, user = kari))

        client.patchWithJwtUser(kari, "api/reports/${report.reportId}") {
            contentType(ContentType.Application.Json)
            setBody(teamBody(teamA))
        }.status shouldBe HttpStatusCode.OK
    }

    @Test
    fun `admin can move any report to any team`() = withTestApi {
        val report = reportRepository.upsertReport(dummyReportV4(orgUnit = teamA, user = stranger))

        client.patchWithJwtUser(admin, "api/reports/${report.reportId}") {
            contentType(ContentType.Application.Json)
            setBody(teamBody(teamC))
        }.status shouldBe HttpStatusCode.OK

        client.getWithJwtUser(admin, "api/reports/${report.reportId}").assert {
            json()["team"]["name"].asText() shouldBe "Team C"
        }
    }

    @Test
    fun `client-supplied team fields are ignored`() = withTestApi {
        val report = reportRepository.upsertReport(dummyReportV4(orgUnit = teamA, user = stranger))

        client.patchWithJwtUser(admin, "api/reports/${report.reportId}") {
            contentType(ContentType.Application.Json)
            setBody("""{"team":{"id":"${teamC.id}","name":"Forged","email":"forged@test.nav"}}""")
        }.status shouldBe HttpStatusCode.OK

        client.getWithJwtUser(admin, "api/reports/${report.reportId}").assert {
            json()["team"]["name"].asText() shouldBe "Team C"
        }
    }

    @Test
    fun `unknown team is 404`() = withTestApi {
        val report = reportRepository.upsertReport(dummyReportV4(orgUnit = teamA, user = stranger))

        client.patchWithJwtUser(admin, "api/reports/${report.reportId}") {
            contentType(ContentType.Application.Json)
            setBody("""{"team":{"id":"does-not-exist","name":"x","email":"x@test.nav"}}""")
        }.status shouldBe HttpStatusCode.NotFound
    }

    @Test
    fun `archived report cannot be moved`() = withTestApi {
        val report = reportRepository.upsertReport(dummyReportV4(orgUnit = teamA, user = stranger))
        reportRepository.archiveReport(report.reportId, stranger.email.str(), null)

        client.patchWithJwtUser(admin, "api/reports/${report.reportId}") {
            contentType(ContentType.Application.Json)
            setBody(teamBody(teamB))
        }.status shouldBe HttpStatusCode.Conflict
    }
}
