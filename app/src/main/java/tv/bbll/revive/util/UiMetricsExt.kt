package tv.bbll.revive.util

import android.content.Context
import android.view.View

/**
 * Concise dp-to-px helpers avoiding repeated `context.resources.displayMetrics.density` boilerplate.
 */
fun Context.dp(value: Float): Int = (value * resources.displayMetrics.density).toInt()

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

fun Context.dpF(value: Float): Float = value * resources.displayMetrics.density

fun View.dp(value: Float): Int = context.dp(value)

fun View.dp(value: Int): Int = context.dp(value)

fun View.dpF(value: Float): Float = context.dpF(value)
