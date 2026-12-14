package com.example.voiceassistant.domain.repository

import com.example.voiceassistant.domain.model.ContactMatch

sealed interface ContactSearchResult {
    data class Success(val contacts: List<ContactMatch>) : ContactSearchResult
    data object PermissionDenied : ContactSearchResult
    data class Error(val message: String) : ContactSearchResult
}

interface ContactRepository {
    suspend fun searchContacts(query: String): ContactSearchResult
    fun hasReadContactsPermission(): Boolean
}
