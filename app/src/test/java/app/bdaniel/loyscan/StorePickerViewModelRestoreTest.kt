package app.bdaniel.loyscan

import androidx.lifecycle.SavedStateHandle
import androidx.navigation.testing.invoke
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.cash.turbine.test
import app.bdaniel.loyscan.testing.FakeStoreRepository
import app.bdaniel.loyscan.testing.MainDispatcherRule
import app.bdaniel.loyscan.testing.aStore
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The store picker as Hilt builds it, through the constructor that takes the navigation entry's [SavedStateHandle]
 * (#60). Robolectric, since reading the route needs Android's Bundle; the picker's other tests use the plain one.
 */
@RunWith(AndroidJUnit4::class)
class StorePickerViewModelRestoreTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val first = aStore(id = "first", name = "First Store")
    private val second = aStore(id = "second", name = "Second Store", aliases = listOf("Other"))
    private val repository = FakeStoreRepository(listOf(second, first))

    @Test
    fun theQuery_isKeptInTheNavigationEntrysHandle_andRestoredFromIt() = runTest {
        val first = SavedStateHandle(route = StorePicker())
        StorePickerViewModel(repository, first) { "HU" }.onQueryChange("other")

        val restored = StorePickerViewModel(repository, SavedStateHandle(first.keys().associateWith { first.get<Any>(it) })) { "HU" }

        assertThat(restored.query.value).isEqualTo("other")
        restored.stores.test {
            assertThat(expectMostRecentItem()).containsExactly(second)
        }
    }
}
