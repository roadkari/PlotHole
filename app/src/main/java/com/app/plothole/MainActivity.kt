package com.app.plothole

import android.content.res.AssetManager
import androidx.appcompat.app.AppCompatActivity
import android.os.Bundle
import com.app.plothole.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Pass the AssetManager to C++ to load the .onnx file
        binding.sampleText.text = loadAndRunModel(assets)
    }

    external fun loadAndRunModel(assetManager: AssetManager): String

    companion object {
        init {
            System.loadLibrary("plothole")
        }
    }
}