package com.neu.acceleration.controller

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore

object DataStoreHelper {
    
    // 创建DataStore扩展属性
    private val Context.meshDataStore: DataStore<Preferences> by preferencesDataStore(
        name = "mesh_preferences"
    )
    
    /**
     * 创建DataStore实例
     */
    fun createDataStore(context: Context): DataStore<Preferences> {
        return context.meshDataStore
    }
} 