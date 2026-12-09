package com.vesperworship.app.nativebridge

object VesperNative {
    init {
        System.loadLibrary("vesper_core")
    }

    external fun initEngine(dataDir: String): String
    external fun getStateJson(): String
    external fun searchScripture(query: String, translation: String): String
    external fun setPreview(title: String, subtitle: String, body: String, sourceKind: String): String
    external fun publishPreview(): String
    external fun publishDirect(title: String, subtitle: String, body: String, sourceKind: String): String
    external fun setOutputMode(mode: String): String
    external fun setTheme(themeId: String): String
    external fun setScalePercent(scale: Int): String
    external fun setPresentationStyle(fontFamily: String, fontWeight: String, textAlign: String, lineSpacingPct: Int): String
    external fun setCustomBgPath(path: String): String
    external fun setChoirSongLyrics(songId: String, lyrics: String): String
    external fun stepLivePage(delta: Int): String
    external fun clearLive(): String
    external fun addServiceItem(kind: String, title: String, subtitle: String, body: String): String
    external fun removeServiceItem(id: String): String
    external fun moveServiceItem(id: String, direction: Int): String
    external fun upsertHymn(id: String, title: String, author: String, body: String): String
    external fun removeHymn(id: String): String
    external fun undoRemoveHymn(): String
    external fun saveSermonNote(title: String, body: String): String
    external fun upsertChoirSong(id: String, title: String, keySig: String, bpm: Int, ytUrl: String): String
    external fun addChoirTrack(songId: String, role: String, label: String, localPath: String, sourceUrl: String): String
    external fun removeChoirTrack(songId: String, trackId: String): String
    external fun removeChoirSong(songId: String): String
    external fun setChoirSessionMode(mode: String, hostName: String): String
    external fun setHostActiveSong(songId: String, songTitle: String): String
    external fun setHostPlayback(playing: Boolean, startAtMs: Long, posMs: Long): String
    external fun assignMemberRole(memberId: String, role: String): String
    external fun scanChoirHosts(): String
    external fun setCalibrationOffset(offsetMs: Int): String
    external fun setChoirEq(enabled: Boolean, preset: String, bandsCsv: String): String
    external fun setChoirPartOffsets(offsetsJson: String): String
    external fun startYouTubeIngest(songId: String, role: String, ytUrl: String): Boolean
    external fun cancelIngest()
    external fun getIngestStatusJson(): String
    external fun startLanServer(port: Int): Boolean
    external fun stopLanServer(): Boolean
    external fun isUpdateNewer(current: String, latest: String): Boolean
    external fun approveChoirMember(memberId: String): String
    external fun removeChoirMember(memberId: String): String
    external fun rotateChoirPairingCode(): String
    external fun rotateLanToken(): String
}
