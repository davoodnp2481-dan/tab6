package com.industrial.simulator.components

/** Component types that act as coils: their reference drives all contacts with the same reference. */
object CoilTypes {
    private val onDelay = setOf("timer_ton", "timer_sd", "timer_tonf", "timer_unit")
    private val offDelay = setOf("timer_tof")
    private val plain = setOf(
        "coil", "relay_coil", "relay_special", "relay_polar", "relay_em", "relay_remanent",
        "relay_bimetal", "relay_oc", "relay_rev", "contactor", "relay_unit", "phase_mon", "rcd", "photo_sw",
    )
    fun isTimer(type: String) = type in onDelay || type in offDelay
    fun isOnDelay(type: String) = type in onDelay
    fun isCoil(type: String) = type in plain || isTimer(type)
}
