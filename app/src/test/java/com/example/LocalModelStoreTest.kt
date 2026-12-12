package com.example

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.SavedModelEntity
import com.example.data.StudioRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A forged model must reach the local database, and a delete must remove it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LocalModelStoreTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: StudioRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java
        ).allowMainThreadQueries().build()
        repository = StudioRepository(database.studioDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun forgedModel(title: String = "Floor Lamp") = SavedModelEntity(
        title = title,
        prompt = "a low-poly floor lamp",
        category = "Prop & Gear",
        detailLevel = "Stylized",
        blueprintJson = """{"title":"$title"}""",
        vertexCount = 120,
        triangleCount = 200,
        partCount = 3,
        primaryColorHex = "#22D3EE"
    )

    @Test
    fun `forged model is saved to the local database and can be deleted`() = runTest {
        val newId = repository.saveModel(forgedModel())

        assertTrue("save must return a row id", newId > 0)
        val saved = repository.models.first()
        assertEquals(1, saved.size)
        assertEquals("Floor Lamp", saved.single().title)
        assertEquals(newId, saved.single().id)

        repository.deleteModel(newId)

        assertTrue("model must be gone after delete", repository.models.first().isEmpty())
    }

    @Test
    fun `delete removes only the chosen model`() = runTest {
        val keepId = repository.saveModel(forgedModel("Vase"))
        val dropId = repository.saveModel(forgedModel("Crate"))

        repository.deleteModel(dropId)

        val left = repository.models.first()
        assertEquals(1, left.size)
        assertEquals(keepId, left.single().id)
        assertEquals("Vase", left.single().title)
    }
}
