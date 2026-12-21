package dev.stammkneipe.makarra.ui.settings

import androidx.annotation.StringRes
import dev.stammkneipe.makarra.R

/** A joint or body area a profile can mark (issue #438). Ids match the Worker; order is its display order. */
enum class LimitedJoint(
    val id: String,
    @StringRes val label: Int,
) {
    Knee("knee", R.string.settings_joint_knee),
    Shoulder("shoulder", R.string.settings_joint_shoulder),
    LowerBack("lower_back", R.string.settings_joint_lower_back),
    Hip("hip", R.string.settings_joint_hip),
    Ankle("ankle", R.string.settings_joint_ankle),
    Wrist("wrist", R.string.settings_joint_wrist),
    Elbow("elbow", R.string.settings_joint_elbow),
    Neck("neck", R.string.settings_joint_neck),
}
