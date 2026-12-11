package io.github.aedev.flow.ui.screens.music

/**
 * Which catalog the Music tab used to open on, from when YouTube, On this device and Web were
 * separate views. The Music page now shows every source at once, so nothing reads the choice; the
 * type stays because the stored setting is still written and read by its preference.
 */
enum class MusicSource { YOUTUBE, ON_DEVICE, WEB }
