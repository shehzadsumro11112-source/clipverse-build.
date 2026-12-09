package com.clipverse.app

import android.app.Activity
import android.os.Bundle
import android.view.TextureView
import android.widget.FrameLayout

/** Plain host with one TextureView — the same kind of surface the editor preview (PlayerView + TextureView) uses. */
class TestHostActivity : Activity() {
    lateinit var tv: TextureView
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tv = TextureView(this)
        setContentView(FrameLayout(this).also { it.addView(tv, FrameLayout.LayoutParams(320, 240)) })
    }
}
