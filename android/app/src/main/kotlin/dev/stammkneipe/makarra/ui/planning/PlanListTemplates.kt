package dev.stammkneipe.makarra.ui.planning

import dev.stammkneipe.makarra.data.DeleteTemplatePayload
import dev.stammkneipe.makarra.data.PatchTemplatePayload
import dev.stammkneipe.makarra.model.OutboxEntry
import dev.stammkneipe.makarra.model.OutboxKind
import dev.stammkneipe.makarra.model.Template

// What the outbox still owes for templates, over the rows the plan list shows.

/** A queued delete hides the template; a queued routine pause wins over the stored `paused`, the last first. */
internal fun queuedTemplates(
    templates: List<Template>,
    pending: List<OutboxEntry>,
): List<Template> {
    val deleted =
        pending
            .filter { it.kind == OutboxKind.DeleteTemplate }
            .mapNotNull { decodeOutboxPayload(DeleteTemplatePayload.serializer(), it.payloadJson)?.id }
            .toSet()
    val paused =
        pending
            .filter { it.kind == OutboxKind.PatchTemplate }
            .mapNotNull { decodeOutboxPayload(PatchTemplatePayload.serializer(), it.payloadJson) }
            .associate { it.id to it.paused }
    return templates
        .filterNot { it.id in deleted }
        .map { template -> paused[template.id]?.let { template.copy(paused = it) } ?: template }
}

internal fun OutboxEntry.templateTarget(): String? =
    when (kind) {
        OutboxKind.PatchTemplate -> decodeOutboxPayload(PatchTemplatePayload.serializer(), payloadJson)?.id
        OutboxKind.DeleteTemplate -> decodeOutboxPayload(DeleteTemplatePayload.serializer(), payloadJson)?.id
        else -> null
    }

internal fun PlanListState.hideTemplate(id: String): PlanListState =
    copy(templates = templates.map { list -> list.filterNot { it.id == id } })
