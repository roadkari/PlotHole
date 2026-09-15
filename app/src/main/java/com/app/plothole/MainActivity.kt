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

        // 1. Boot up the model once
        val isModelLoaded = initModel(assets)

        if (isModelLoaded) {
            // 2. Create a dummy FloatArray simulating our 3 features
            val dummyFeatures = floatArrayOf(0.5f, 1.2f, 0.8f)

            // 3. Fire the fast inference loop
            val predictedClass = predict(dummyFeatures)
            binding.sampleText.text = "Stateful Inference RI Class: $predictedClass"
        } else {
            binding.sampleText.text = "Error: Failed to load model."
        }
    }

    // New split JNI signatures
    external fun initModel(assetManager: AssetManager): Boolean
    external fun predict(features: FloatArray): Int

    companion object {
        init {
            System.loadLibrary("plothole")
        }
    }
}