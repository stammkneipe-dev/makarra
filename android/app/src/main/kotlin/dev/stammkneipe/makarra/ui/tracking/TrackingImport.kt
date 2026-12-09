package dev.stammkneipe.makarra.ui.tracking

/**
 * #167: the Health Connect import of one Tracking page, run each time the page resumes and before its list
 * loads, so imported rows show at once. The app checks the read permission inside; [None] imports nothing.
 */
fun interface TrackingImport {
    suspend fun run(page: TrackerPage)

    companion object {
        val None = TrackingImport { }
    }
}
