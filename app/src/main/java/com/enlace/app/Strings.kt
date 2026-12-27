package com.enlace.app

/** Every text the user reads, in one place. Rioplatense Spanish. */
object Strings {
    const val APP = "Enlace"

    const val UNLINKED_TITLE = "Vinculá este dispositivo con tu compu"
    const val UNLINKED_STEPS = "1. En la compu abrí «Enlace».\n2. Tocá el botón y apuntá al QR."
    const val SCAN = "Escanear QR"
    const val SCAN_PROMPT = "Apuntá al QR de la compu"
    const val PAIRING = "Vinculando…"
    const val PAIR_BAD_QR = "Ese QR no es de Enlace"
    const val PAIR_EXPIRED = "El QR venció. Generá uno nuevo en la compu."
    const val PAIR_UNREACHABLE = "No llegué a la compu. Fijate que estén en el mismo Wi-Fi."
    const val PAIRED = "Vinculado con"

    const val SEARCHING = "buscando"
    const val CONNECTED = "conectada"
    const val PC_OFF = "apagada"
    const val AWAY = "Estás en otra red: anda en el Wi-Fi de tu casa"
    const val UNAUTHORIZED = "La compu ya no reconoce este dispositivo. Desvinculalo y vinculalo de nuevo."
    const val UNLINK = "Desvincular"
    const val UNLINK_CONFIRM = "¿Desvincular este dispositivo de la compu?"
    const val CANCEL = "Cancelar"
    const val VERSION = "Versión "
    const val OFF = "apagado"
    const val OFF_SHORT = "no"

    fun percent(level: Int) = "$level\u00A0%"

    const val MIC = "Micrófono"
    const val MIC_TURN_ON = "Tocá para prender"
    const val MIC_TURN_OFF = "Apagar"
    const val MIC_CONNECTING = "Conectando…"
    const val MIC_ON = "Micrófono prendido"
    const val MIC_ON_ABOUT = "Micrófono prendido · tocá para apagar"
    const val MIC_RESTING = "En espera: ningún programa lo está usando"
    const val MIC_RECONNECTING = "Se cortó. Reconectando…"
    const val MIC_LOST = "Micrófono apagado: se perdió la conexión con la compu"
    const val MIC_IDLE = "Apagué el micrófono: hacía media hora que la compu no lo usaba"
    const val MIC_NO_PERMISSION = "Sin permiso de micrófono no puedo prenderlo"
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

    const val POWER = "Apagar o bloquear la compu"
    const val POWER_LOCK = "Bloquear"
    const val POWER_RESTART = "Reiniciar"
    const val POWER_OFF = "Apagar"
    const val POWER_WAKE = "Prender la compu"
    const val POWER_WAKING = "Prendiendo…"
    const val POWER_WAKING_ABOUT = "Tarda más o menos un minuto"
    const val POWER_NO_ANSWER = "No contestó. Tocá para probar de nuevo."
    fun powerConfirm(what: String) = "¿$what la compu? Se cierra lo que esté abierto."

    const val SHARE_SENDING = "Enviando a la compu…"
    const val SHARE_CLIPBOARD_DONE = "Listo: pegalo en la compu"
    const val SHARE_SAVED = "Guardado en Descargas de la compu"
    const val SHARE_EMPTY = "No hay nada para enviar"
    const val SHARE_TOO_BIG = "Es demasiado grande para enviar"
    const val SHARE_FAILED = "No encontré la compu"
    const val SHARE_QUEUED = "No llego a la compu: queda guardado y se manda solo cuando vuelvas a casa"
    const val SHARE_WAITING_ONE = "1 cosa espera para mandarse a la compu"
    const val SHARE_WAITING_MANY = "%d cosas esperan para mandarse a la compu"
    const val SHARE_FLUSHED_ONE = "Llegó a la compu 1 cosa que estaba esperando (en Descargas)"
    const val SHARE_FLUSHED_MANY = "Llegaron a la compu %d cosas que estaban esperando (en Descargas)"
    const val SHARE_NOT_LINKED = "Este dispositivo no está vinculado. Abrí Enlace."

    const val INBOX = "De la compu"
    const val INBOX_COPIED = "Copiado, listo para pegar"
    const val INBOX_IN_GALLERY = "Guardado en Galería"
    const val INBOX_IN_DOWNLOADS = "Guardado en Descargas"
    const val INBOX_FAILED = "No pude guardar lo que mandó la compu"
    const val INBOX_NO_APP = "No hay una app para abrirlo"

    const val ACTIONS = "Botones"
    const val ACTION_FAILED = "No se pudo"
    const val WIDGET_UNREACHABLE = "No encontré la compu"
}
