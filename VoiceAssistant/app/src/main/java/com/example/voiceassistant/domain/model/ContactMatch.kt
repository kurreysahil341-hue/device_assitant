package com.example.voiceassistant.domain.model

data class PhoneNumberEntry(
    val number: String,
    val label: String = "Mobile"
)

data class ContactMatch(
    val id: String,
    val displayName: String,
    val phoneNumbers: List<PhoneNumberEntry>
)
