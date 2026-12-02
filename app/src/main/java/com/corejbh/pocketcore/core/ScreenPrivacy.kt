package com.corejbh.pocketcore.core

import android.view.WindowManager

/**
 * The window flag this app's screens are drawn under, given the user's setting.
 *
 * One function so the rule can be stated and tested without a window: on is
 * `FLAG_SECURE`, off is no flag at all. It is deliberately not a second
 * preference read - the state the activity watches is the only source, so a
 * settings write and the window cannot disagree (versionCode 30).
 */
internal fun secureWindowFlag(enabled: Boolean): Int =
    if (enabled) WindowManager.LayoutParams.FLAG_SECURE else 0
