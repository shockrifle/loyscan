package app.bdaniel.loyscan.testing

import android.app.backup.BackupAgent
import android.app.backup.FullBackupDataOutput
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.UserHandle
import app.bdaniel.loyscan.R
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter.from
import java.io.File

/** One file a backup wrote: where it came from, and what was in it. */
class ArchivedFile(val domain: String, val file: File, val content: ByteArray) {
    val name: String get() = file.name
}

/**
 * Android's `FullBackup` with its native tar writer (#24) replaced by a list. Everything above it is the platform's own:
 * which folder a file belongs to, the rules files, and what `BackupAgent.onFullBackup` walks for a transfer. Use it with
 * `@Config(shadows = [ShadowFullBackup::class])`.
 */
@Implements(className = "android.app.backup.FullBackup")
class ShadowFullBackup {
    companion object {
        val archived = mutableListOf<ArchivedFile>()

        @JvmStatic
        @Implementation
        @Suppress("UNUSED_PARAMETER")
        fun backupToTar(
            packageName: String?, domain: String, linkDomain: String?, rootPath: String?, path: String, output: FullBackupDataOutput,
        ): Int {
            File(path).takeIf { it.isFile }?.let { archived += ArchivedFile(domain, it, it.readBytes()) }
            return 0
        }
    }
}

/** Where Android's backup goes: its transport flags, and the hidden destination it tells an agent on Android 13+. */
enum class BackupTarget(val flags: Int, val destination: Int) {
    CLOUD(flags = 0, destination = 0),
    NEW_PHONE(flags = BackupAgent.FLAG_DEVICE_TO_DEVICE_TRANSFER, destination = 1),
}

/** Runs [agent] as Android does for a full backup to [target], and returns the files it wrote, in order. */
fun fullBackup(context: Context, agent: BackupAgent, target: BackupTarget, quota: Long = 25L * 1024 * 1024): List<ArchivedFile> {
    start(context, agent, target)
    ShadowFullBackup.archived.clear()
    agent.onFullBackup(
        ReflectionHelpers.callConstructor(
            FullBackupDataOutput::class.java,
            from(Long::class.javaPrimitiveType, quota),
            from(Int::class.javaPrimitiveType, target.flags),
        ),
    )
    return ShadowFullBackup.archived.toList()
}

/**
 * Hands [files] to [agent] as Android does when it restores a backup from [target]. [afterEachFile] is what else the
 * app's process does meanwhile (#367); a restore that isn't [finished] broke off after the last of [files].
 */
fun restore(
    context: Context,
    agent: BackupAgent,
    target: BackupTarget,
    files: List<ArchivedFile>,
    finished: Boolean = true,
    afterEachFile: () -> Unit = {},
) {
    start(context, agent, target)
    files.forEach { archived ->
        val source = File.createTempFile("restore", null, context.cacheDir).apply { writeBytes(archived.content) }
        ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY).use { data ->
            agent.onRestoreFile(data, archived.content.size.toLong(), archived.file, BackupAgent.TYPE_FILE, 0b110_000_000, 0)
        }
        afterEachFile()
    }
    if (finished) agent.onRestoreFinished()
}

private fun start(context: Context, agent: BackupAgent, target: BackupTarget) {
    // The platform caches the rules with their paths per package; each test has its own data folder.
    ReflectionHelpers.getStaticField<MutableMap<*, *>>(Class.forName("android.app.backup.FullBackup"), "kPackageBackupSchemeMap").clear()
    // Every installed app has one; Robolectric leaves it null, which the platform's check of a file's folder can't take.
    context.applicationInfo.nativeLibraryDir = File(context.dataDir, "lib").path
    // The rules the manifest names (BackupRulesTest checks it does): Robolectric doesn't read them from it.
    ReflectionHelpers.setField(context.applicationInfo, "fullBackupContent", R.xml.backup_rules)
    if (Build.VERSION.SDK_INT >= 31) {
        ReflectionHelpers.setField(context.applicationInfo, "dataExtractionRulesRes", R.xml.data_extraction_rules)
    }
    if (agent.baseContext == null) ReflectionHelpers.callInstanceMethod<Unit>(agent, "attach", from(Context::class.java, PhoneStorage(context)))
    val user: UserHandle = Process.myUserHandle()
    val withDestination = BackupAgent::class.java.methods.any { it.name == "onCreate" && it.parameterTypes.size == 2 }
    if (withDestination) {
        ReflectionHelpers.callInstanceMethod<Unit>(
            agent, "onCreate", from(UserHandle::class.java, user), from(Int::class.javaPrimitiveType, target.destination),
        )
    } else {
        agent.onCreate()
    }
}

/**
 * The app's folders as a phone has them: its own are the credential-protected ones, and the device-protected ones, which
 * the app doesn't use, are elsewhere. Robolectric points the first at a folder of its own, so no file of the app's would be
 * in a place the platform backs up.
 */
private class PhoneStorage(context: Context) : ContextWrapper(context) {
    @Suppress("unused") // overrides a method hidden from the SDK's stubs
    fun createCredentialProtectedStorageContext(): Context = this

    override fun createDeviceProtectedStorageContext(): Context = object : ContextWrapper(baseContext) {
        private val root = File(baseContext.dataDir.parentFile, "device-protected")
        override fun getDataDir() = root
        override fun getFilesDir() = File(root, "files")
        override fun getNoBackupFilesDir() = File(root, "no_backup")
        override fun getCacheDir() = File(root, "cache")
        override fun getCodeCacheDir() = File(root, "code_cache")
        override fun getDatabasePath(name: String) = File(root, "databases/$name")

        @Suppress("unused") // hidden too
        fun getSharedPreferencesPath(name: String) = File(root, "shared_prefs/$name")
    }
}
