package tv.bbll.revive.util

import tv.bbll.revive.model.video.VideoModel

/**
 * Pure-JVM helpers for resolving and formatting collaborative video (`staff`) UP主 lists.
 */
object VideoStaffHelper {

    data class StaffEntry(
        val mid: String,
        val name: String,
        val role: String,
        val face: String
    ) {
        fun chipLabel(): String = if (role.isNotEmpty()) "$name · $role" else name
        fun pickerLabel(): String = if (role.isNotEmpty()) "$name  ($role)" else name
    }

    /**
     * Resolves the ordered, deduplicated list of UP主s for a [VideoModel].
     * Uses `video.staff` when present; otherwise falls back to `video.owner`.
     */
    fun resolveStaff(video: VideoModel?): List<StaffEntry> {
        if (video == null) return emptyList()
        val seen = LinkedHashSet<String>()
        val result = mutableListOf<StaffEntry>()
        video.staff.orEmpty().forEach { s ->
            val midStr = if (s.mid > 0L) s.mid.toString() else ""
            val name = s.name.orEmpty().trim()
            if (midStr.isNotEmpty() && name.isNotEmpty() && seen.add(midStr)) {
                result.add(
                    StaffEntry(
                        mid = midStr,
                        name = name,
                        role = s.title.orEmpty().trim(),
                        face = s.face.orEmpty()
                    )
                )
            }
        }
        if (result.isNotEmpty()) return result

        val owner = video.owner
        val ownerMid = owner?.mid.orEmpty().trim()
        val ownerName = owner?.name.orEmpty().trim()
        if (ownerMid.isNotEmpty() && ownerName.isNotEmpty()) {
            result.add(
                StaffEntry(
                    mid = ownerMid,
                    name = ownerName,
                    role = "",
                    face = owner?.face.orEmpty()
                )
            )
        }
        return result
    }

    fun formatSummary(staff: List<StaffEntry>): String =
        staff.joinToString(" · ") { it.pickerLabel() }
}
