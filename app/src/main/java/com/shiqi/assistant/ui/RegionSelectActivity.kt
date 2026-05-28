package com.shiqi.assistant.ui

import android.graphics.Bitmap
import android.os.Bundle
import android.widget.Button
import android.widget.ImageView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.shiqi.assistant.R
import com.shiqi.assistant.service.OverlayService
import com.shiqi.assistant.util.ConfigManager

class RegionSelectActivity : AppCompatActivity() {

    private lateinit var config: ConfigManager
    private lateinit var regionSelectView: RegionSelectView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_region_select)

        config = ConfigManager(this)
        regionSelectView = findViewById(R.id.region_select_view)

        // Show current screenshot as background
        val overlay = OverlayService.instance
        if (overlay != null) {
            val capturer = try {
                val field = overlay.javaClass.getDeclaredField("screenCapturer")
                field.isAccessible = true
                field.get(overlay) as? com.shiqi.assistant.engine.ScreenCapturer
            } catch (_: Exception) { null }

            if (capturer != null) {
                val bitmap = capturer.capture()
                if (bitmap != null) {
                    findViewById<ImageView>(R.id.iv_screenshot).setImageBitmap(bitmap)
                }
            }
        }

        findViewById<Button>(R.id.btn_confirm_region).setOnClickListener {
            val region = regionSelectView.selectedRegion
            if (region == null || region.width() < 10 || region.height() < 10) {
                Toast.makeText(this, "请先拖拽选择一个区域", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            config.ocrRegion = intArrayOf(
                region.left.toInt(),
                region.top.toInt(),
                region.width().toInt(),
                region.height().toInt()
            )
            Toast.makeText(
                this,
                "区域已设置: (${region.left.toInt()},${region.top.toInt()}) ${region.width().toInt()}x${region.height().toInt()}",
                Toast.LENGTH_SHORT
            ).show()
            finish()
        }

        findViewById<Button>(R.id.btn_cancel_region).setOnClickListener {
            finish()
        }
    }
}
