package com.infinite.progress.data

import kotlinx.serialization.json.Json

/**
 * 跨 JNI 的 JSON：必须 encodeDefaults=true，否则 Rust 端 required 字段（如 priority）
 * 会因为 Kotlin 省略默认值而反序列化失败。
 */
val AppJson: Json = Json {
    encodeDefaults = true
    explicitNulls = true
    ignoreUnknownKeys = true
}
