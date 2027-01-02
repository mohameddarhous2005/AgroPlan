package com.agroplan

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class TreatmentProposal(
    val id: String,
    val plotId: String,
    val cropId: String,
    val month: Int,
    val entryKey: String,
    val currentTreatment: String,
    val proposedTreatment: String,
    val reason: String,
    val status: String,
    val createdAt: Long
)

object TreatmentProposalStore {
    private const val PREF_KEY = "treatment_proposals_v1"

    fun exportJson(context: Context): String = JSONArray(
        read(context).map { proposal ->
            JSONObject()
                .put("id", proposal.id)
                .put("plotId", proposal.plotId)
                .put("cropId", proposal.cropId)
                .put("month", proposal.month)
                .put("entryKey", proposal.entryKey)
                .put("currentTreatment", proposal.currentTreatment)
                .put("proposedTreatment", proposal.proposedTreatment)
                .put("reason", proposal.reason)
                .put("status", proposal.status)
                .put("createdAt", proposal.createdAt)
        }
    ).toString()

    fun pendingForCrop(context: Context, cropId: String): List<TreatmentProposal> =
        read(context).filter { it.cropId == cropId && it.status == "pending" }

    fun parseAndSaveFromAi(context: Context, response: String): Int {
        val existing = read(context).toMutableList()
        val parsed = response.lines().mapNotNull { line ->
            val fields = line.trim().split("||", limit = 7)
            if (fields.size != 7 || !fields[0].equals("TREAT", ignoreCase = true)) return@mapNotNull null
            val month = fields[2].trim().toIntOrNull()?.takeIf { it in 1..12 } ?: return@mapNotNull null
            val proposal = TreatmentProposal(
                id = UUID.randomUUID().toString(),
                plotId = PlotStore.activePlotId(context).orEmpty(),
                cropId = fields[1].trim(),
                month = month,
                entryKey = fields[3].trim(),
                currentTreatment = fields[4].trim(),
                proposedTreatment = fields[5].trim(),
                reason = fields[6].trim(),
                status = "pending",
                createdAt = System.currentTimeMillis()
            )
            proposal.takeIf {
                it.cropId.isNotBlank() && it.entryKey.isNotBlank() &&
                    it.currentTreatment.isNotBlank() && it.proposedTreatment.isNotBlank() &&
                    !it.currentTreatment.equals(it.proposedTreatment, ignoreCase = true)
            }
        }
        var added = 0
        parsed.forEach { proposal ->
            val duplicate = existing.any {
                it.cropId == proposal.cropId && it.month == proposal.month &&
                    it.entryKey.equals(proposal.entryKey, ignoreCase = true) && it.status == "pending"
            }
            if (!duplicate) {
                existing.add(proposal)
                added++
            }
        }
        if (added > 0) write(context, existing)
        return added
    }

    fun mark(context: Context, proposalId: String, status: String): Boolean {
        require(status == "approved" || status == "kept")
        val proposals = read(context)
        val index = proposals.indexOfFirst { it.id == proposalId && it.status == "pending" }
        if (index < 0) return false
        val updated = proposals.toMutableList()
        updated[index] = updated[index].copy(status = status)
        write(context, updated)
        return true
    }

    private fun read(context: Context): List<TreatmentProposal> {
        val raw = context.prefs().getString(PREF_KEY, "[]") ?: "[]"
        val array = JSONArray(raw)
        return (0 until array.length()).mapNotNull { index ->
            val value = array.optJSONObject(index) ?: return@mapNotNull null
            TreatmentProposal(
                id = value.optString("id"),
                plotId = value.optString("plotId", PlotStore.activePlotId(context).orEmpty()),
                cropId = value.optString("cropId"),
                month = value.optInt("month"),
                entryKey = value.optString("entryKey"),
                currentTreatment = value.optString("currentTreatment"),
                proposedTreatment = value.optString("proposedTreatment"),
                reason = value.optString("reason"),
                status = value.optString("status", "pending"),
                createdAt = value.optLong("createdAt")
            )
        }
    }

    private fun write(context: Context, proposals: List<TreatmentProposal>) {
        val array = JSONArray()
        proposals.forEach { proposal ->
            array.put(
                JSONObject()
                    .put("id", proposal.id)
                    .put("plotId", proposal.plotId)
                    .put("cropId", proposal.cropId)
                    .put("month", proposal.month)
                    .put("entryKey", proposal.entryKey)
                    .put("currentTreatment", proposal.currentTreatment)
                    .put("proposedTreatment", proposal.proposedTreatment)
                    .put("reason", proposal.reason)
                    .put("status", proposal.status)
                    .put("createdAt", proposal.createdAt)
            )
        }
        context.prefs().edit().putString(PREF_KEY, array.toString()).apply()
    }
}
