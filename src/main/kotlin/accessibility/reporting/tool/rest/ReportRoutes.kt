package accessibility.reporting.tool.rest

import accessibility.reporting.tool.authentication.User
import accessibility.reporting.tool.authentication.user
import accessibility.reporting.tool.authentication.userOrNull
import accessibility.reporting.tool.database.LocalDateTimeHelper
import accessibility.reporting.tool.database.OrganizationRepository
import accessibility.reporting.tool.database.ReportRepository
import accessibility.reporting.tool.wcag.*
import com.fasterxml.jackson.annotation.JsonFormat
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.plugins.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import java.time.LocalDateTime
import java.util.UUID

fun Route.jsonApiReports(reportRepository: ReportRepository, organizationRepository: OrganizationRepository) {

    route("reports") {
        get {
            call.respond(reportRepository.getReports<ReportListItem>(ReportType.SINGLE))
        }
        get("archived") {
            val user = call.user
            call.respond(reportRepository.getArchivedReports().map {
                ArchivedReportListItem(it, canRestore = it.report.writeAccess(user))
            })
        }
        post("/new") {
            val report = call.receive<NewReport>()
            val organizationUnit = organizationRepository.getOrganizationUnit(report.teamId)

            val newReport = reportRepository.upsertReport(
                SucessCriteriaV1.newReport(
                    organizationUnit = organizationUnit,
                    reportId = UUID.randomUUID().toString(),
                    url = report.urlTilSiden,
                    user = call.user,
                    descriptiveName = report.name,
                    isPartOfNavNo = report.isPartOfNavNo ?: true
                )
            )
            call.respondText(status = HttpStatusCode.OK, provider = {
                """{
     "id": "${newReport.reportId}"}
            """.trimMargin()
            }
            )
        }
        route("{id}") {
            route("archive") {
                post {
                    val id = call.reportId
                    val user = call.user
                    val report = reportRepository.getReport<Report>(id) ?: throw ResourceNotFoundException("report", id)
                    if (!report.writeAccess(user)) throw NoWriteAccessException(id, user.email.str())
                    val reason = call.receiveNullable<ArchiveRequest>()?.reason?.trim()?.takeIf { it.isNotEmpty() }
                    reportRepository.archiveReport(id, archivedBy = user.email.str(), reason = reason)
                    call.respond(HttpStatusCode.OK)
                }
                delete {
                    val id = call.reportId
                    val user = call.user
                    val report = reportRepository.getReport<Report>(id) ?: throw ResourceNotFoundException("report", id)
                    if (!report.writeAccess(user)) throw NoWriteAccessException(id, user.email.str())
                    reportRepository.unarchiveReport(id)
                    call.respond(HttpStatusCode.OK)
                }
            }
            get {
                val id = call.reportId

                val result = reportRepository.getReport<Report>(id)
                    ?.also {
                        if (it.reportType == ReportType.AGGREGATED) {
                            throw BadRequestException("Rapport med $id er en samlerapport, tilgjengelig på api/reports/aggregated/$id")
                        }
                    }
                    ?.toFullReportWithAccessPolicy(call.userOrNull, reportRepository.getArchiveInfo(id))
                    ?: throw ResourceNotFoundException("report", id)

                call.respond(result)
            }
            patch {
                val id = call.reportId
                val updates = call.receive<ReportUpdate>()

                val existingReport =
                    reportRepository.getReport<Report>(id) ?: throw ResourceNotFoundException(type = "Report", id = id)
                if (reportRepository.getArchiveInfo(id) != null) throw ReportArchivedException(id)

                var updatedReport = existingReport.copy(
                    descriptiveName = updates.descriptiveName ?: existingReport.descriptiveName,
                    url = updates.url ?: existingReport.url,
                    organizationUnit = organizationRepository.resolveReassignment(existingReport, updates.team, call.user),
                    author = updates.author ?: existingReport.author,
                    lastChanged = LocalDateTimeHelper.nowAtUtc(),
                    lastUpdatedBy = call.user.toAuthor(),
                    notes = updates.notes ?: existingReport.notes,
                    isPartOfNavNo = updates.isPartOfNavNo ?: existingReport.isPartOfNavNo
                )

                updates.successCriteria?.let { pendingUpdateList ->
                    val currentCriteria = existingReport.successCriteria
                    val newCriteria = currentCriteria.map { currentCriterion ->
                        val updatedCriterion = pendingUpdateList.find { it.number == currentCriterion.number }
                        if (updatedCriterion != null) {
                            SuccessCriterion(
                                name = currentCriterion.name,
                                description = currentCriterion.description,
                                principle = currentCriterion.principle,
                                guideline = currentCriterion.guideline,
                                tools = currentCriterion.tools,
                                number = currentCriterion.number,
                                breakingTheLaw = updatedCriterion.breakingTheLaw ?: currentCriterion.breakingTheLaw,
                                lawDoesNotApply = updatedCriterion.lawDoesNotApply ?: currentCriterion.lawDoesNotApply,
                                tooHardToComply = updatedCriterion.tooHardToComply ?: currentCriterion.tooHardToComply,
                                contentGroup = updatedCriterion.contentGroup ?: currentCriterion.contentGroup,
                                status = updatedCriterion.status?.let { Status.valueOf(it) }
                                    ?: currentCriterion.status,
                                wcagUrl = currentCriterion.wcagUrl,
                                helpUrl = currentCriterion.helpUrl,
                                wcagVersion = currentCriterion.wcagVersion
                            ).apply {
                                wcagLevel = currentCriterion.wcagLevel
                            }
                        } else {
                            currentCriterion
                        }
                    }

                    updatedReport = updatedReport.updateCriteria(newCriteria, call.user)
                }

                reportRepository.upsertReport(updatedReport)
                call.respond(HttpStatusCode.OK)
            }
        }


        //TODO: remove
        get("/list") {
            call.respond(reportRepository.getReports<ReportListItem>())
        }

        patch("/{id}/update") {
            val id = call.parameters["id"] ?: throw BadPathParameterException("Missing id")
            val updates = call.receive<ReportUpdate>()

            val existingReport =
                reportRepository.getReport<Report>(id) ?: throw ResourceNotFoundException(type = "Report", id = id)
            if (reportRepository.getArchiveInfo(id) != null) throw ReportArchivedException(id)

            var updatedReport = existingReport.copy(
                descriptiveName = updates.descriptiveName ?: existingReport.descriptiveName,
                url = updates.url ?: existingReport.url,
                organizationUnit = organizationRepository.resolveReassignment(existingReport, updates.team, call.user),
                author = updates.author ?: existingReport.author,
                lastChanged = LocalDateTimeHelper.nowAtUtc(),
                lastUpdatedBy = call.user.toAuthor(),
                notes = updates.notes ?: existingReport.notes,
                isPartOfNavNo = updates.isPartOfNavNo ?: existingReport.isPartOfNavNo
            )

            updates.successCriteria?.let { pendingUpdateList ->
                val currentCriteria = existingReport.successCriteria
                val newCriteria = currentCriteria.map { currentCriterion ->
                    val updatedCriterion = pendingUpdateList.find { it.number == currentCriterion.number }
                    if (updatedCriterion != null) {
                        SuccessCriterion(
                            name = currentCriterion.name,
                            description = currentCriterion.description,
                            principle = currentCriterion.principle,
                            guideline = currentCriterion.guideline,
                            tools = currentCriterion.tools,
                            number = currentCriterion.number,
                            breakingTheLaw = updatedCriterion.breakingTheLaw ?: currentCriterion.breakingTheLaw,
                            lawDoesNotApply = updatedCriterion.lawDoesNotApply ?: currentCriterion.lawDoesNotApply,
                            tooHardToComply = updatedCriterion.tooHardToComply ?: currentCriterion.tooHardToComply,
                            contentGroup = updatedCriterion.contentGroup ?: currentCriterion.contentGroup,
                            status = updatedCriterion.status?.let { Status.valueOf(it) }
                                ?: currentCriterion.status,
                            wcagUrl = currentCriterion.wcagUrl,
                            helpUrl = currentCriterion.helpUrl,
                            wcagVersion = currentCriterion.wcagVersion
                        ).apply {
                            wcagLevel = currentCriterion.wcagLevel
                        }
                    } else {
                        currentCriterion
                    }
                }

                updatedReport = updatedReport.updateCriteria(newCriteria, call.user)
            }

            reportRepository.upsertReport(updatedReport)
            call.respond(HttpStatusCode.OK)
        }
    }
}

class ArchiveRequest(val reason: String? = null)

class NewReport(val name: String, val urlTilSiden: String, val teamId: String, val isPartOfNavNo: Boolean? = null)

class FullReportWithAccessPolicy(
    override val reportId: String,
    override val descriptiveName: String?,
    override val url: String,
    val team: OrganizationUnit?,
    val author: Author?,
    val successCriteria: List<SuccessCriterion>,
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")
    val created: LocalDateTime,
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")
    val lastChanged: LocalDateTime,
    val hasWriteAccess: Boolean,
    val lastUpdatedBy: String,
    val isPartOfNavNo: Boolean,
    val notes: String,
    val validationWarnings: List<ValidationWarning>,
    val archive: ArchiveInfoResponse? = null
) : ReportContent


data class ReportUpdate(
    val descriptiveName: String? = null,
    val url: String? = null,
    val team: OrganizationUnit? = null,
    val author: Author? = null,
    val created: String? = null,
    val lastChanged: String? = null,
    val successCriteria: List<SuccessCriterionUpdate>? = null,
    val isPartOfNavNo: Boolean? = null,
    val notes: String? = null
)

data class SuccessCriterionUpdate(
    val number: String,
    val breakingTheLaw: String? = null,
    val lawDoesNotApply: String? = null,
    val tooHardToComply: String? = null,
    val contentGroup: String? = null,
    val status: String? = null
)

/**
 * Reassign rule: admins may move a report to any team; others need write access to the report
 * and must belong to the target team. The target is always looked up server-side, so the
 * client-supplied team name/email/members are ignored.
 */
private fun OrganizationRepository.resolveReassignment(
    report: Report,
    requested: OrganizationUnit?,
    user: User
): OrganizationUnit? {
    if (requested == null || requested.id == report.organizationUnit?.id) return report.organizationUnit
    val target = getOrganizationUnit(requested.id) ?: throw ResourceNotFoundException("team", requested.id)
    val allowed = user.isAdmin() || (report.writeAccess(user) && target.hasWriteAccess(user))
    if (!allowed) throw NoReassignAccessException(report.reportId, target.id, user.email.str())
    return target
}

private val ApplicationCall.reportId
    get() = parameters["id"] ?: throw BadPathParameterException("Missing report {id}")
