package com.kitsch.gx85sync.protocol

object Gx85Defaults {
    const val CAMERA_IP = "192.168.54.1"
    const val CAMERA_SUBNET = "192.168.54."
    const val SSDP_GROUP = "239.255.255.250"
    const val SSDP_PORT = 1900
    const val ST_MEDIA_SERVER = "urn:schemas-upnp-org:device:MediaServer:1"
    const val DLNA_PORT = 60606
    const val FALLBACK_DESC_PATH = "/Lumix/Server0/ddd"
    const val CDS_PATH = "/Server0/CDS_control"
    const val FROM_CP = "LumixLink2.0"
    const val SOAP_ACTION = "urn:schemas-upnp-org:service:ContentDirectory:1#Browse"
    const val PLAY_MODE_COMMAND = "camcmd&value=playmode"
    const val PAGE_SIZE = 50
    const val GALLERY_ALBUM = "GX85Sync"
}
