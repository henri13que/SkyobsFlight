package com.skyguard.flight

internal fun carrierMark(id: String): Int? = when (id) {
    "wizzair" -> R.drawable.sg_logo_wizzair
    "ryanair" -> R.drawable.sg_logo_ryanair
    "turkishairlines" -> R.drawable.sg_logo_turkishairlines
    "lufthansa" -> R.drawable.sg_logo_lufthansa
    "easyjet" -> R.drawable.sg_logo_easyjet
    "qatarairways" -> R.drawable.sg_logo_qatarairways
    "aeroflot" -> R.drawable.sg_logo_aeroflot
    "emirates" -> R.drawable.sg_logo_emirates
    else -> null
}
