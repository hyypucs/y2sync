package com.hyypucs.y2sync.data.network

data class WebDavResource(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val contentLength: Long,
    val lastModified: String?
)
