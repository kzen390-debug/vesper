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
    external fun setScalePercent(scale: Int): String
    external fun stepLivePage(delta: Int): String
    external fun toggleBlackout(): String
    external fun clearLive(): String
    external fun addServiceItem(kind: String, title: String, subtitle: String, body: String): String
    external fun removeServiceItem(id: String): String
    external fun moveServiceItem(id: String, direction: Int): String
    external fun upsertHymn(id: String, title: String, author: String, body: String): String
    external fun removeHymn(id: String): String
    external fun undoRemoveHymn(): String
    external fun saveSermonNote(title: String, body: String): String
    external fun startLanServer(port: Int): Boolean
    external fun stopLanServer(): Boolean
    external fun isUpdateNewer(current: String, latest: String): Boolean
}
