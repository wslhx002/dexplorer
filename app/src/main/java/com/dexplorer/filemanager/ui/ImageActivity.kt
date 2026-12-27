package com.dexplorer.filemanager.ui

import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.os.Bundle
import android.view.Gravity
import android.view.ScaleGestureDetector
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import com.dexplorer.filemanager.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min

class ImageActivity : ToolActivity() {
    private var scale = 1f
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val file = File(intent.getStringExtra("path") ?: run { finish(); return })
        val image = ImageView(this).apply {
            setBackgroundColor(getColor(R.color.ink))
            scaleType = ImageView.ScaleType.MATRIX
            contentDescription = file.name
        }
        val detector = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val nextScale = min(8f, max(0.2f, scale * detector.scaleFactor))
                val factor = nextScale / scale
                scale = nextScale
                image.imageMatrix = Matrix(image.imageMatrix).apply { postScale(factor, factor, detector.focusX, detector.focusY) }
                return true
            }
        })
        image.setOnTouchListener { _, event -> detector.onTouchEvent(event); true }
        setToolContent(file.name, image, "双指缩放 · ${file.absolutePath}")
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(file.absolutePath, options)
                    options.inSampleSize = max(1, max(options.outWidth, options.outHeight) / 4096)
                    options.inJustDecodeBounds = false
                    BitmapFactory.decodeFile(file.absolutePath, options) ?: throw IllegalArgumentException("不支持的图片格式")
                }
            }
            result.onSuccess { bitmap ->
                image.setImageBitmap(bitmap)
                image.post { scale = min(image.width.toFloat() / bitmap.width, image.height.toFloat() / bitmap.height).coerceAtMost(1f); image.imageMatrix = Matrix().apply { postScale(scale, scale); postTranslate((image.width - bitmap.width * scale) / 2, (image.height - bitmap.height * scale) / 2) } }
            }.onFailure { Toast.makeText(this@ImageActivity, "图片加载失败：${it.message}", Toast.LENGTH_LONG).show() }
        }
    }
}
