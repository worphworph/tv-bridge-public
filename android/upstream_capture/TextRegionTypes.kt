package com.bernaferrari.changedetection.detection

enum class TextRegionIssue { NO_MATCH, EXCLUDED, EMPTY_TEXT, NOT_VISIBLE, INVALID_SYNTAX, NON_HTML, MULTIPLE_MATCHES }

enum class TextRegionFailure { INVALID_SELECTOR, REGION_MISSING, HTML_REQUIRED }

class TextRegionException(val failure: TextRegionFailure, cause: Throwable? = null, val issue: TextRegionIssue? = null) :
    IllegalArgumentException(
        if (issue == TextRegionIssue.MULTIPLE_MATCHES) {
            "Screenshot monitoring supports one selected area. Choose one element or switch to Text."
        } else {
            when (failure) {
                TextRegionFailure.INVALID_SELECTOR -> "Use a valid CSS selector without regular-expression selectors."
                TextRegionFailure.REGION_MISSING -> "The selected region was not found. Check the selection or preview the page again."
                TextRegionFailure.HTML_REQUIRED -> "Region selection requires an HTML response."
            }
        },
        cause,
    )
