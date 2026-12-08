package com.stoneofhope.stoneofhope.data.notes

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.stoneofhope.stoneofhope.data.image.NoteImageStore
import com.stoneofhope.stoneofhope.data.local.entity.NoteEntity
import com.stoneofhope.stoneofhope.data.model.NoteType
import java.time.Instant
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/** Port of iOS `DailyReviewImageTests`. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DailyReviewImageTest {

    private val store = NoteImageStore(ApplicationProvider.getApplicationContext<Context>())

    private fun note(path: String?) = NoteEntity(
        id = "n", noteType = NoteType.Image, content = "", createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH, imagePath = path,
    )

    @Test fun imageNoteIsReviewedOnlyWhenItsPhotoCanBeShown() {
        val saved = store.save(Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888))!!
        assertTrue(store.hasImage(note(saved.original)))
        assertFalse(store.hasImage(note("missing.jpg")))
        assertFalse(store.hasImage(note(null)))
        store.file(saved.original).writeText("not a picture")
        assertFalse(store.hasImage(note(saved.original)))
    }
}
