package com.example.voiceassistant.domain.model

enum class SystemAppTarget(
    val displayName: String,
    val aliases: List<String>,
    val knownPackages: List<String>
) {
    PHONE(
        displayName = "Phone",
        aliases = listOf("phone", "dialer", "call app", "फोन", "डायलर"),
        knownPackages = listOf("com.google.android.dialer", "com.android.dialer", "com.samsung.android.dialer")
    ),
    CONTACTS(
        displayName = "Contacts",
        aliases = listOf("contacts", "contact", "phonebook", "कॉन्टैक्ट्स", "संपर्क"),
        knownPackages = listOf("com.google.android.contacts", "com.android.contacts", "com.samsung.android.app.contacts")
    ),
    MESSAGES(
        displayName = "Messages",
        aliases = listOf("messages", "message", "sms", "messaging", "मैसेज", "संदेश"),
        knownPackages = listOf("com.google.android.apps.messaging", "com.android.messaging", "com.samsung.android.messaging")
    ),
    CAMERA(
        displayName = "Camera",
        aliases = listOf("camera", "cam", "कैमरा"),
        knownPackages = listOf("com.android.camera", "com.android.camera2", "com.google.android.GoogleCamera", "com.sec.android.app.camera")
    ),
    GALLERY(
        displayName = "Gallery",
        aliases = listOf("gallery", "photos", "google photos", "गैलरी", "फोटो"),
        knownPackages = listOf("com.google.android.apps.photos", "com.android.gallery3d", "com.sec.android.gallery3d")
    ),
    GOOGLE_MAPS(
        displayName = "Google Maps",
        aliases = listOf("google maps", "maps", "map", "navigation", "मैप्स", "गूगल मैप्स", "नक्शा"),
        knownPackages = listOf("com.google.android.apps.maps")
    ),
    YOUTUBE(
        displayName = "YouTube",
        aliases = listOf("youtube", "yt", "यूट्यूब"),
        knownPackages = listOf("com.google.android.youtube")
    ),
    WHATSAPP(
        displayName = "WhatsApp",
        aliases = listOf("whatsapp", "whats app", "व्हाट्सएप", "वाट्सएप"),
        knownPackages = listOf("com.whatsapp", "com.whatsapp.w4b")
    ),
    SETTINGS(
        displayName = "Settings",
        aliases = listOf("settings", "setting", "सेटिंग्स", "सेटिंग"),
        knownPackages = listOf("com.android.settings")
    ),
    FILES(
        displayName = "Files",
        aliases = listOf("files", "file manager", "my files", "फाइल्स", "फाइल मैनेजर"),
        knownPackages = listOf("com.google.android.apps.nbu.files", "com.android.documentsui", "com.sec.android.app.myfiles")
    ),
    CALCULATOR(
        displayName = "Calculator",
        aliases = listOf("calculator", "calc", "कैलकुलेटर"),
        knownPackages = listOf("com.google.android.calculator", "com.android.calculator2", "com.sec.android.app.popupcalculator")
    ),
    CLOCK(
        displayName = "Clock",
        aliases = listOf("clock", "alarm", "timer", "क्लॉक", "अलार्म", "घड़ी"),
        knownPackages = listOf("com.google.android.deskclock", "com.android.deskclock", "com.sec.android.app.clockpackage")
    ),
    BROWSER(
        displayName = "Browser",
        aliases = listOf("browser", "chrome", "google chrome", "internet", "ब्राउज़र", "क्रोम"),
        knownPackages = listOf("com.android.chrome", "org.mozilla.firefox", "com.sec.android.app.sbrowser", "com.android.browser")
    );

    companion object {
        fun fromQuery(query: String): SystemAppTarget? {
            val normalized = query.trim().lowercase()
            if (normalized.isBlank()) return null
            return entries.firstOrNull { target ->
                target.aliases.any { alias ->
                    normalized == alias || normalized.contains(alias)
                }
            }
        }
    }
}
