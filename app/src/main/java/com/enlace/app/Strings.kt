package com.enlace.app

/**
 * Every text the user reads, in one place. Rioplatense Spanish, in the voice of a published
 * product and not of a chat: "PC", never "compu" (`docs/look.md` of estilo, "Words").
 */
object Strings {
    const val APP = "Enlace"

    const val UNLINKED_TITLE = "Vinculá este dispositivo con tu PC"
    const val UNLINKED_STEPS = "1. En la PC, abrí «Enlace».\n2. Tocá el botón y escaneá el código QR."
    const val SCAN = "Escanear código QR"
    const val SCAN_PROMPT = "Apuntá la cámara al código QR de la PC"
    const val PAIRING = "Vinculando…"
    const val PAIR_BAD_QR = "El código QR no es de Enlace"
    const val PAIR_EXPIRED = "El código QR venció. Generá uno nuevo en la PC."
    const val PAIR_UNREACHABLE = "No se pudo conectar con la PC. Revisá que ambos dispositivos estén en la misma red Wi-Fi."
    const val PAIRED = "Dispositivo vinculado"

    const val SEARCHING = "Buscando la PC…"
    const val CONNECTED = "PC conectada"
    const val PC_OFF = "PC apagada"
    const val PC_TURNING_OFF = "Apagando la PC…"
    const val PC_RESTARTING = "Reiniciando la PC…"
    const val AWAY = "Solo disponible en la red Wi-Fi de tu casa"
    const val UNAUTHORIZED = "La PC ya no reconoce este dispositivo. Desvinculalo y volvé a vincularlo."
    const val UNLINK = "Desvincular"
    const val UNLINK_CONFIRM = "¿Desvincular este dispositivo?"
    const val UNLINK_ABOUT = "Para volver a usarlo, escaneá de nuevo el código QR de la PC."
    const val CANCEL = "Cancelar"
    const val VERSION = "Versión "
    const val OFF = "apagado"

    fun percent(level: Int) = "$level\u00A0%"

    const val MIC = "Micrófono"
    const val MIC_TURN_ON = "Tocá para encender"
    const val MIC_TURN_OFF = "Apagar"
    const val MIC_CONNECTING = "Conectando…"
    const val MIC_ON = "Micrófono encendido"
    const val MIC_ON_ABOUT = "Micrófono encendido · Tocá para apagar"
    const val MIC_RESTING = "En espera: ningún programa lo está usando"
    const val MIC_RECONNECTING = "Conexión interrumpida. Reconectando…"
    const val MIC_LOST = "Micrófono apagado: se perdió la conexión con la PC"
    const val MIC_IDLE = "Micrófono apagado tras 30 minutos sin uso"
    const val MIC_NO_PERMISSION = "Enlace necesita permiso para usar el micrófono"
    const val MIC_FAILED = "No se pudo encender el micrófono"
    const val MIC_CHANNEL = "Micrófono"

    /** 12:04, or 1:02:04 from an hour on. */
    fun clock(seconds: Long): String {
        val rest = "%02d:%02d".format(seconds / 60 % 60, seconds % 60)
        return if (seconds < 3600) rest else "${seconds / 3600}:$rest"
    }

    const val LAMP = "Luz"
    const val LAMP_NIGHT = "Noche"
    const val LAMP_WARM = "Cálida"
    const val LAMP_STUDY = "Estudio"
    const val LAMP_IS_OFF = "Apagada"
    const val LAMP_SILENT = "No responde"
    const val LAMP_UNREACHABLE = "La luz no responde"

    const val SOUND = "Volumen"
    const val SOUND_MUTED = "Silencio"
    const val SOUND_PLAY = "Reproducir"
    const val SOUND_PAUSE = "Pausar"
    const val SOUND_NEXT = "Siguiente"

    const val POWER = "Apagar o bloquear la PC"
    const val POWER_MENU = "Opciones de energía"
    const val POWER_LOCK = "Bloquear"
    const val POWER_RESTART = "Reiniciar"
    const val POWER_OFF = "Apagar"
    const val POWER_ON = "Encender"
    const val POWER_WAKE = "Encender la PC"
    const val POWER_WAKING = "Encendiendo…"
    const val POWER_WAKING_ABOUT = "Unos 30 segundos"
    const val POWER_NO_ANSWER = "No respondió. Revisá que esté enchufada y volvé a intentar."
    const val POWER_UNKNOWN = "Encendido no disponible"
    const val POWER_UNKNOWN_ABOUT = "Para activarlo, abrí Enlace una vez con la PC encendida."
    const val POWER_TURNING_OFF = "Apagando…"
    const val POWER_RESTARTING = "Reiniciando…"
    const val POWER_LOCKED = "PC bloqueada"
    const val POWER_CLOSES = "Se cerrarán los programas abiertos."
    const val POWER_COMES_BACK = "Podés volver a encenderla desde la app."
    fun powerConfirm(what: String) = "¿$what la PC?"

    const val SHARE_SENDING = "Enviando a la PC…"
    const val SHARE_CLIPBOARD_DONE = "Copiado en el portapapeles de la PC"
    const val SHARE_SAVED = "Guardado en Descargas de la PC"
    const val SHARE_EMPTY = "No hay contenido para enviar"
    const val SHARE_TOO_BIG = "El contenido es demasiado grande para enviarlo"
    const val SHARE_FAILED = "No se encontró la PC"
    const val SHARE_QUEUED = "PC no disponible. Se enviará cuando vuelva a conectarse."
    const val SHARE_WAITING_ONE = "1 elemento pendiente de envío"
    const val SHARE_WAITING_MANY = "%d elementos pendientes de envío"
    const val SHARE_FLUSHED_ONE = "Se envió 1 elemento pendiente a Descargas de la PC"
    const val SHARE_FLUSHED_MANY = "Se enviaron %d elementos pendientes a Descargas de la PC"
    const val SHARE_NOT_LINKED = "Este dispositivo no está vinculado. Abrí Enlace para vincularlo."

    const val INBOX = "Recibido de la PC"
    const val INBOX_COPIED = "Copiado en el portapapeles"
    const val INBOX_IN_GALLERY = "Guardado en Galería"
    const val INBOX_IN_DOWNLOADS = "Guardado en Descargas"
    const val INBOX_FAILED = "No se pudo guardar el contenido recibido"
    const val INBOX_NO_APP = "No hay ninguna aplicación para abrirlo"

    const val ACTIONS = "Acciones"
    const val ACTION_FAILED = "No se pudo completar la acción"
    const val WIDGET_UNREACHABLE = "No se encontró la PC"
}
