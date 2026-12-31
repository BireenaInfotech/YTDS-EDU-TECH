package com.ytdsedutech.app.domain.model

import com.google.gson.annotations.SerializedName

data class PaidPdfItem(
    @SerializedName("id") val id: String,
    @SerializedName("title") val title: String,
    @SerializedName("description") val description: String?,
    @SerializedName("category") val category: String?,
    @SerializedName("file_url") val file_url: String,
    @SerializedName("file_size") val fileSize: String?,
    @SerializedName("upload_date") val uploadDate: String?,
    @SerializedName("price") val price: Double
) {
    val fileUri: String get() = file_url
}

data class PaidPdfListResponse(
    @SerializedName("success") val success: Boolean,
    @SerializedName("data") val data: List<PaidPdfItem>?
)