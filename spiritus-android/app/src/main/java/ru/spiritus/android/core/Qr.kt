package ru.spiritus.android.core

import android.graphics.Bitmap

/** QR-код квадратной картинкой [size]×[size] (чёрное на белом). */
fun encodeQr(text: String, size: Int): Bitmap {
    val matrix = com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, size, size)
    val pixels = IntArray(size * size)
    for (y in 0 until size) for (x in 0 until size) pixels[y * size + x] = if (matrix[x, y]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}
