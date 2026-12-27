package com.app.plothole.engine

import android.content.res.AssetManager

object AiEngine {
    init {
        System.loadLibrary("plothole")
    }

    external fun initModel(assetManager: AssetManager): Boolean
    external fun predict(waveform: FloatArray, speedKmh: Float): Int
    external fun predictLogits(waveform: FloatArray, speedKmh: Float): FloatArray?
    external fun getH3Hexagon(lat: Double, lng: Double, res: Int): String
    external fun getH3GridDisk(hexId: String, k: Int): Array<String>
    external fun getH3CellCenter(hexId: String): DoubleArray?
}