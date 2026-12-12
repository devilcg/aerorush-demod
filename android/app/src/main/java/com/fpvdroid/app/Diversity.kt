package com.fpvdroid.app

/** What a watch does with the two antennas (native/radio/diversity.h). code: 0 off, 1 combine, 2 best. */
enum class Diversity(val code: Int) { OFF(0), BEST(2), COMBINE(1) }
