package app.bdaniel.loyscan.testing

import android.app.ActivityManager
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAppTask

/**
 * One of the app's tasks as `ActivityManager.appTasks` lists it (#85), in Recents until the app takes it out. Robolectric
 * registers none itself (`ShadowActivityManager.setAppTasks`), and gives every activity the task id 0.
 */
fun anAppTask(id: Int): ActivityManager.AppTask = ShadowAppTask.newInstance().also { task ->
    shadowOf(task).setTaskInfo(ActivityManager.RecentTaskInfo().apply { taskId = id })
}
