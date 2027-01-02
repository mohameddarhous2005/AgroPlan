package com.agroplan

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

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

    @Deprecated("AI proposals without official source reports are not accepted.")
    @Suppress("UNUSED_PARAMETER")
    fun parseAndSaveFromAi(context: Context, response: String): Int = 0

    fun mark(context: Context, proposalId: String, status: String): Boolean {
        require(status == "kept") { "Legacy proposals cannot be applied without an official source report." }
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
