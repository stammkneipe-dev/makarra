package dev.stammkneipe.makarra.ui.settings

import dev.stammkneipe.makarra.health.HealthAccess

/** What the settings list shows beside the model state: Health Connect and the gyms (#291). */
class SettingsServices(
    val health: HealthAccess? = null,
    val gyms: GymStore? = null,
)
