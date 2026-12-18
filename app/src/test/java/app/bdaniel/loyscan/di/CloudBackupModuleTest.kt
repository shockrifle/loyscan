package app.bdaniel.loyscan.di

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.bdaniel.loyscan.testing.aLoyaltyCardEntity
import app.bdaniel.loyscan.testing.aStoreEntity
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import java.io.RandomAccessFile

/** Settings' answer to "does it all fit?" is about the app's own files, as the backup agent's is (#24). */
@RunWith(AndroidJUnit4::class)
class CloudBackupModuleTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun photosPastAndroidsLimit_areCountedAsLeftOut() = runBlocking<Unit> {
        val photos = CardPhotosModule.provideFileCardPhotos(context)
        val db = DatabaseModule.provideAppDatabase(context, photos)
        try {
            db.storeDao().insert(aStoreEntity())
            db.loyaltyCardDao().insert(aLoyaltyCardEntity(frontPhotoPath = "front", backPhotoPath = "back"))
            listOf("front", "back").map(photos::file).forEach { file ->
                file.parentFile!!.mkdirs()
                RandomAccessFile(file, "rw").use { it.setLength(15L * 1024 * 1024) } // two don't fit in 25 MB
            }

            assertThat(CloudBackupModule.provideCloudBackupSpace(context).photosLeftOut()).isEqualTo(1)
        } finally {
            db.close()
            context.deleteDatabase("loyscan.db")
            photos.file("front").parentFile!!.deleteRecursively()
        }
    }
}
