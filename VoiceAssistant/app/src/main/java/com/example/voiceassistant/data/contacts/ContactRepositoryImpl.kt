package com.example.voiceassistant.data.contacts

import android.Manifest
import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import com.example.voiceassistant.domain.intent.CommandProcessor
import com.example.voiceassistant.domain.model.ContactMatch
import com.example.voiceassistant.domain.model.PhoneNumberEntry
import com.example.voiceassistant.domain.repository.ContactRepository
import com.example.voiceassistant.domain.repository.ContactSearchResult
import com.example.voiceassistant.utils.PhoneNumberValidator
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ContactRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val contentResolver: ContentResolver
) : ContactRepository {

    override fun hasReadContactsPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
    }

    override suspend fun searchContacts(query: String): ContactSearchResult = withContext(Dispatchers.IO) {
        if (!hasReadContactsPermission()) {
            return@withContext ContactSearchResult.PermissionDenied
        }

        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) {
            return@withContext ContactSearchResult.Success(emptyList())
        }

        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.TYPE,
            ContactsContract.CommonDataKinds.Phone.LABEL
        )

        val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY} LIKE ?"
        val selectionArgs = arrayOf("%$cleanQuery%")
        val sortOrder = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY} ASC"

        return@withContext try {
            val grouped = linkedMapOf<String, Pair<String, LinkedHashMap<String, PhoneNumberEntry>>>()

            contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                sortOrder
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY)
                val numberIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val typeIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.TYPE)
                val labelIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.LABEL)

                while (cursor.moveToNext()) {
                    val contactId = if (idIdx >= 0) cursor.getString(idIdx).orEmpty() else ""
                    val displayName = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                    val rawNumber = if (numberIdx >= 0) cursor.getString(numberIdx).orEmpty() else ""
                    val normalizedNumber = PhoneNumberValidator.normalize(rawNumber)

                    if (contactId.isBlank() || displayName.isBlank() || normalizedNumber.isBlank()) {
                        continue
                    }

                    val phoneType = if (typeIdx >= 0) cursor.getInt(typeIdx) else ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE
                    val customLabel = if (labelIdx >= 0) cursor.getString(labelIdx) else null
                    val label = ContactsContract.CommonDataKinds.Phone.getTypeLabel(
                        context.resources,
                        phoneType,
                        customLabel
                    ).toString()

                    val entry = grouped.getOrPut(contactId) {
                        displayName to linkedMapOf()
                    }
                    entry.second.putIfAbsent(
                        normalizedNumber,
                        PhoneNumberEntry(number = rawNumber.trim(), label = label)
                    )
                }
            }

            val results = grouped.entries.map { (id, pair) ->
                ContactMatch(
                    id = id,
                    displayName = pair.first,
                    phoneNumbers = pair.second.values.toList()
                )
            }
            if (results.isNotEmpty()) {
                return@withContext ContactSearchResult.Success(results)
            }

            // Fuzzy similar-spelling fallback when exact/substring query finds no contacts
            val normQuery = cleanQuery.lowercase().replace(Regex("\\s+"), " ").trim()
            val queryWords = normQuery.split(" ").filter { it.length >= 2 }
            val allGrouped = linkedMapOf<String, Pair<String, LinkedHashMap<String, PhoneNumberEntry>>>()
            contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                sortOrder
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY)
                val numberIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val typeIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.TYPE)
                val labelIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.LABEL)

                while (cursor.moveToNext()) {
                    val contactId = if (idIdx >= 0) cursor.getString(idIdx).orEmpty() else ""
                    val displayName = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                    val rawNumber = if (numberIdx >= 0) cursor.getString(numberIdx).orEmpty() else ""
                    val normalizedNumber = PhoneNumberValidator.normalize(rawNumber)
                    if (contactId.isBlank() || displayName.isBlank() || normalizedNumber.isBlank()) continue

                    val phoneType = if (typeIdx >= 0) cursor.getInt(typeIdx) else ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE
                    val customLabel = if (labelIdx >= 0) cursor.getString(labelIdx) else null
                    val label = ContactsContract.CommonDataKinds.Phone.getTypeLabel(
                        context.resources,
                        phoneType,
                        customLabel
                    ).toString()
                    val entry = allGrouped.getOrPut(contactId) { displayName to linkedMapOf() }
                    entry.second.putIfAbsent(
                        normalizedNumber,
                        PhoneNumberEntry(number = rawNumber.trim(), label = label)
                    )
                }
            }

            val fuzzyResults = allGrouped.entries.mapNotNull { (id, pair) ->
                val normName = pair.first.lowercase().replace(Regex("\\s+"), " ").trim()
                val nameWords = normName.split(" ").filter { it.isNotEmpty() }
                val fullDist = CommandProcessor.levenshteinDistance(normQuery, normName)
                val fullMax = if (normName.length >= 6) 2 else 1
                var best = if (fullDist <= fullMax) fullDist else Int.MAX_VALUE

                if (queryWords.size == nameWords.size && queryWords.size > 1) {
                    var total = 0
                    var allClose = true
                    for (i in queryWords.indices) {
                        val d = CommandProcessor.levenshteinDistance(queryWords[i], nameWords[i])
                        val maxW = if (maxOf(queryWords[i].length, nameWords[i].length) >= 6) 2 else 1
                        if (d > maxW) {
                            allClose = false
                            break
                        }
                        total += d
                    }
                    if (allClose && total < best) best = total
                }

                for (qw in queryWords) {
                    if (qw.length < 3) continue
                    val maxW = if (qw.length >= 6) 2 else 1
                    for (nw in nameWords) {
                        if (nw.length < 3) continue
                        val d = CommandProcessor.levenshteinDistance(qw, nw)
                        if (d <= maxW && d < best) best = d
                    }
                }

                if (best != Int.MAX_VALUE) {
                    ContactMatch(id = id, displayName = pair.first, phoneNumbers = pair.second.values.toList()) to best
                } else {
                    null
                }
            }.sortedBy { it.second }.map { it.first }

            ContactSearchResult.Success(fuzzyResults)
        } catch (_: SecurityException) {
            ContactSearchResult.PermissionDenied
        } catch (e: Exception) {
            ContactSearchResult.Error(e.localizedMessage ?: "Failed to search contacts.")
        }
    }
}
