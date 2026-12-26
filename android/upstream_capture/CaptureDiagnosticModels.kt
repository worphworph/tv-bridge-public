package com.bernaferrari.changedetection.diagnostics

/** Fixed values only: request URLs are compared in memory and never retained in a report. */
enum class TlsRequestKind { MAIN_DOCUMENT, SUBRESOURCE, UNKNOWN }

enum class TlsUrlRelation { REQUESTED, STARTED, COMMITTED, SAME_ORIGIN, DIFFERENT_ORIGIN, UNKNOWN }

data class DiagnosticTlsContext(
    val primary: Int,
    val errors: List<Int>,
    val requestKind: TlsRequestKind,
    val relation: TlsUrlRelation,
    val navigationStarted: Boolean,
    val committed: Boolean,
    val finished: Boolean,
    /** Whether the refusal immediately blocks navigation. Nonblocking resources can still fail captured-content validation. */
    val blocking: Boolean = true,
)

/** Current document state when an older capture is rejected; no URLs or document identifiers. */
data class DiagnosticDocumentContext(val navigationStarted: Boolean, val committed: Boolean, val finished: Boolean, val mainPending: Boolean)

/** Geometry/resource state only. Numeric bounds also apply when importing older reports. */
data class CaptureDiagnostic(
    val nativeWidth: Int,
    val nativeHeight: Int,
    val layoutWidthTenths: Int,
    val visualWidthTenths: Int,
    val nativeScaleMilli: Int,
    val densityMilli: Int,
    val selectedMatches: Int,
    val selectedWidthTenths: Int,
    val selectedHeightTenths: Int,
    val fontsLoading: Boolean,
    val pendingImages: Int,
) {
    fun bounded() = copy(nativeWidth = nativeWidth.coerceIn(0, 16_384), nativeHeight = nativeHeight.coerceIn(0, 32_768), layoutWidthTenths = layoutWidthTenths.coerceIn(0, 200_000), visualWidthTenths = visualWidthTenths.coerceIn(0, 200_000), nativeScaleMilli = nativeScaleMilli.coerceIn(0, 50_000), densityMilli = densityMilli.coerceIn(0, 16_000), selectedMatches = selectedMatches.coerceIn(0, 1_000), selectedWidthTenths = selectedWidthTenths.coerceIn(0, 1_000_000), selectedHeightTenths = selectedHeightTenths.coerceIn(0, 1_000_000), pendingImages = pendingImages.coerceIn(0, 1_000))
}

