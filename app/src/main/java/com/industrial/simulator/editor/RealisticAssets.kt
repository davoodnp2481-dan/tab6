package com.industrial.simulator.editor

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.industrial.simulator.R

/** Pictures used by the animated view (motors, breakers, timer, push buttons, signal lamps). */
object RealisticAssets {
    var motor1: ImageBitmap? = null
        private set
    var motor3: ImageBitmap? = null
        private set
    private val pics = HashMap<String, ImageBitmap>()

    val hasImages: Boolean get() = motor1 != null && motor3 != null
    fun pic(key: String): ImageBitmap? = pics[key]

    fun load(ctx: Context) {
        if (hasImages) return
        val r = ctx.resources
        motor1 = BitmapFactory.decodeResource(r, R.drawable.ed_motor_1ph)?.asImageBitmap()
        motor3 = BitmapFactory.decodeResource(r, R.drawable.ed_motor_3ph)?.asImageBitmap()
        val ids = mapOf(
            "mcb1" to R.drawable.pic_mcb1, "mcb3" to R.drawable.pic_mcb3, "mccb3" to R.drawable.pic_mccb3,
            "timer" to R.drawable.pic_timer,
            "pb_stop" to R.drawable.pic_pb_stop, "pb_start" to R.drawable.pic_pb_start,
            "pb_dual" to R.drawable.pic_pb_dual, "pb_estop" to R.drawable.pic_pb_estop,
            "lamp_green" to R.drawable.pic_lamp_green, "lamp_yellow" to R.drawable.pic_lamp_yellow,
            "lamp_red" to R.drawable.pic_lamp_red,
            "contactor" to R.drawable.pic_contactor,
            "k_coil" to R.drawable.pic_k_coil, "k_power" to R.drawable.pic_k_power,
            "k_no" to R.drawable.pic_k_no, "k_nc" to R.drawable.pic_k_nc,
            "motor6" to R.drawable.pic_motor6, "led" to R.drawable.pic_led,
        )
        for ((k, id) in ids) BitmapFactory.decodeResource(r, id)?.let { pics[k] = it.asImageBitmap() }
    }
}
