package btm.m.auraplayer.data

import org.json.JSONObject

/**
 * 本地歌单只保存 [Song.key]，而波点、落雪这类云端歌曲永远不会出现在本地曲库里。
 * 这里提供一份精简快照，让本地歌单能把云端歌曲原样还原出来，无需先下载到本地。
 */
internal fun Song.encodeRef(): JSONObject = JSONObject()
    .put("id", id)
    .put("title", title)
    .put("artist", artist)
    .put("album", album)
    .put("albumId", albumId)
    .put("artistId", artistId)
    .put("duration", duration)
    .put("uri", uri)
    .put("artwork", artwork)
    .put("cloud", cloud)
    .put("provider", provider)
    .put("vip", vip)
    .put("albumRemoteId", albumRemoteId)
    .put("lxPlatform", lxPlatform)
    .put("lxRemoteId", lxRemoteId)
    .put("artists", encodeSongArtists(artists))

internal fun decodeSongRef(json: JSONObject): Song = Song(
    id = json.optLong("id"),
    title = json.optString("title"),
    artist = json.optString("artist"),
    album = json.optString("album"),
    albumId = json.optLong("albumId"),
    artistId = json.optLong("artistId"),
    duration = json.optLong("duration"),
    uri = json.optString("uri"),
    artwork = json.optString("artwork"),
    cloud = json.optBoolean("cloud", true),
    provider = json.optString("provider"),
    vip = json.optBoolean("vip"),
    albumRemoteId = json.optString("albumRemoteId"),
    lxPlatform = json.optString("lxPlatform"),
    lxRemoteId = json.optString("lxRemoteId"),
    artists = decodeSongArtists(json.optString("artists")),
)
