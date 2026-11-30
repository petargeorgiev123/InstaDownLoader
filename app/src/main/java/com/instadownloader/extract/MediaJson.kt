package com.instadownloader.extract

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/** Fields of a post found in one of Instagram's JSON shapes. */
internal data class MediaFields(
    val videoUrl: String?,
    /** null when the JSON doesn't say. */
    val isVideo: Boolean?,
    val owner: String?,
    val thumbnailUrl: String?,
) {
    val foundAnything get() = videoUrl != null || isVideo != null || thumbnailUrl != null
}

/**
 * Reads post fields from Instagram JSON without depending on exact paths, which change often:
 * the first `video_url` / `video_versions[0].url`, `is_video` / `media_type`, `owner.username` /
 * `user.username` and `display_url` / `image_versions2.candidates[0].url` found anywhere in the tree.
 */
internal object MediaJson {

    val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(text: String): JsonElement? = runCatching { json.parseToJsonElement(text) }.getOrNull()

    fun find(root: JsonElement): MediaFields = MediaFields(
        videoUrl = firstString(root) { obj ->
            obj.str("video_url") ?: (obj["video_versions"] as? JsonArray)?.firstObj()?.str("url")
        },
        isVideo = firstValue(root) { obj ->
            obj.prim("is_video")?.booleanOrNull ?: obj.prim("media_type")?.intOrNull?.let { it == 2 }
        },
        owner = firstString(root) { obj ->
            (obj["owner"] as? JsonObject)?.str("username") ?: (obj["user"] as? JsonObject)?.str("username")
        },
        thumbnailUrl = firstString(root) { obj ->
            obj.str("display_url")
                ?: obj.str("thumbnail_src")
                ?: ((obj["image_versions2"] as? JsonObject)?.get("candidates") as? JsonArray)?.firstObj()?.str("url")
        },
    )

    private fun firstString(el: JsonElement, pick: (JsonObject) -> String?): String? =
        firstValue(el) { obj -> pick(obj)?.takeIf { it.isNotBlank() } }

    private fun <T : Any> firstValue(el: JsonElement, pick: (JsonObject) -> T?): T? {
        when (el) {
            is JsonObject -> {
                pick(el)?.let { return it }
                for (child in el.values) firstValue(child, pick)?.let { return it }
            }
            is JsonArray -> for (child in el) firstValue(child, pick)?.let { return it }
            else -> Unit
        }
        return null
    }

    private fun JsonObject.prim(key: String) = this[key] as? JsonPrimitive
    private fun JsonObject.str(key: String) = prim(key)?.takeIf { it.isString }?.contentOrNull
    private fun JsonArray.firstObj() = firstOrNull() as? JsonObject
}
