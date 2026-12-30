package com.personal.vehicleledger.ui.home

import android.graphics.Bitmap
import android.graphics.BitmapFactory

/** Largest power-of-two reduction that keeps both sides at least [coverPx], so a cropped photo is never enlarged. */
internal fun photoSampleSize(width: Int, height: Int, coverPx: Int): Int {
    if (coverPx <= 0) return 1
    var sample = 1
    while (width / (sample * 2) >= coverPx && height / (sample * 2) >= coverPx) sample *= 2
    return sample
}

/** Decodes a photo just large enough to cover a square of [coverPx]. A 12 MP photo takes 48 MB in full. */
internal fun decodePhotoCovering(path: String, coverPx: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    val options = BitmapFactory.Options().apply { inSampleSize = photoSampleSize(bounds.outWidth, bounds.outHeight, coverPx) }
    return BitmapFactory.decodeFile(path, options)
}
