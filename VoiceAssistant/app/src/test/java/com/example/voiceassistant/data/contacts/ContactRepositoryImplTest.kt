package com.example.voiceassistant.data.contacts

import android.Manifest
import android.app.Application
import android.content.ContentResolver
import android.database.MatrixCursor
import android.provider.ContactsContract
import androidx.test.core.app.ApplicationProvider
import com.example.voiceassistant.domain.repository.ContactSearchResult
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ContactRepositoryImplTest {

    private lateinit var application: Application
    private lateinit var contentResolver: ContentResolver
    private lateinit var repository: ContactRepositoryImpl

    @Before
    fun setup() {
        application = ApplicationProvider.getApplicationContext()
        contentResolver = mockk()
        repository = ContactRepositoryImpl(application, contentResolver)
    }

    @Test
    fun `searchContacts returns PermissionDenied when READ_CONTACTS is missing`() = runTest {
        shadowOf(application).denyPermissions(Manifest.permission.READ_CONTACTS)

        val result = repository.searchContacts("Rahul")

        assertEquals(ContactSearchResult.PermissionDenied, result)
    }

    @Test
    fun `searchContacts groups multiple numbers per contact and deduplicates normalized numbers`() = runTest {
        shadowOf(application).grantPermissions(Manifest.permission.READ_CONTACTS)

        val cursor = MatrixCursor(
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.TYPE,
                ContactsContract.CommonDataKinds.Phone.LABEL
            )
        ).apply {
            addRow(arrayOf("101", "Rahul Sharma", "9876543210", ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE, null))
            addRow(arrayOf("101", "Rahul Sharma", "98765 43210", ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE, null))
            addRow(arrayOf("101", "Rahul Sharma", "022-24001122", ContactsContract.CommonDataKinds.Phone.TYPE_WORK, null))
            addRow(arrayOf("102", "Rahul Verma", "9123456789", ContactsContract.CommonDataKinds.Phone.TYPE_HOME, null))
        }

        every {
            contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                any(),
                any(),
                any(),
                any()
            )
        } returns cursor

        val result = repository.searchContacts("Rahul")

        assertTrue(result is ContactSearchResult.Success)
        val contacts = (result as ContactSearchResult.Success).contacts
        assertEquals(2, contacts.size)
        assertEquals("Rahul Sharma", contacts[0].displayName)
        assertEquals(2, contacts[0].phoneNumbers.size)
        assertEquals("Rahul Verma", contacts[1].displayName)
        assertEquals(1, contacts[1].phoneNumbers.size)
    }
}
