package ch.rolfwalker.shiftplanner.update

import ch.rolfwalker.shiftplanner.data.tr

/** Texts of the in-app update (Android only, no iOS keys). */
internal object UpdateTexts {
    fun downloadFailed(detail: String?) = tr("Download fehlgeschlagen", "Download failed") + (detail?.let { " ($it)." } ?: ".")
    fun installFailed(detail: String?) = tr("Installation fehlgeschlagen", "Installation failed") + (detail?.let { ": $it" } ?: ".")
    fun conflict() = tr(
        "Installation nicht möglich: Die APK ist anders signiert oder passt nicht zu diesem Gerät.",
        "Installation not possible: the APK is signed differently or does not fit this device.",
    )
}
