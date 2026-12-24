package app.maparound.car

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.model.Action
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.versioning.CarAppApiLevels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.maparound.i18n.T
import app.maparound.routing.Guidance
import app.maparound.routing.NavigationSession
import app.maparound.routing.TurnList
import app.maparound.ui.Fmt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The turns ahead while navigating, as a list on the car's screen: each turn's arrow, what to do
 * and how far after the one before (from here for the next), "passed" once behind us. Closes when
 * navigation ends or the route changes.
 *
 * The rows are the ones there when the list opened, with the words they had then; only their
 * distances change. Android Auto counts a list with other rows, or rows with other titles, as a new
 * screen, and closes the app at the sixth in a row (quality guideline AC-1): a list that dropped
 * each turn passed did that a few turns after it was opened.
 */
class CarTurnsScreen(carContext: CarContext, private val navigation: CarNavigation) : Screen(carContext) {
    private val route = NavigationSession.state.value.route

    /** The turns listed, each with what it says (fixed when the list opens). */
    private val rows: List<Pair<TurnList.Step, String>> = NavigationSession.state.value.let { nav ->
        val r = route ?: return@let emptyList()
        TurnList.ahead(TurnList.steps(r.points, nav.maneuvers), nav.progress?.alongM ?: 0.0)
            .take(limit())
            .map { it to nav.instruction(it.maneuver) }
    }

    init {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                NavigationSession.state.map { Triple(it.active, it.route, it.progress?.let { p -> Guidance.rounded(p.distanceToNextM) }) }
                    .distinctUntilChanged()
                    .collect { (active, now, _) ->
                        if (!active || now !== route) {
                            screenManager.remove(this@CarTurnsScreen)
                        } else {
                            invalidate()
                            delay(REFRESH_MS) // hosts limit how often a template may change
                        }
                    }
            }
        }
    }

    override fun onGetTemplate(): Template {
        val along = NavigationSession.state.value.progress?.alongM ?: 0.0
        val list = ItemList.Builder().setNoItemsMessage(T.nav.youHaveArrived)
        val next = rows.indexOfFirst { (s, _) -> s.atM >= along - TurnList.JUST_PASSED_M }
        rows.forEachIndexed { i, (s, title) ->
            val text = when {
                next < 0 || i < next -> T.nav.turnPassed
                i == next -> Fmt.distance(Guidance.rounded((s.atM - along).coerceAtLeast(0.0)).toFloat())
                else -> Fmt.distance(Guidance.rounded(s.gapM).toFloat())
            }
            list.addItem(
                Row.Builder()
                    .setTitle(title)
                    .addText(text)
                    .setImage(navigation.icon(s.maneuver.turn, s.maneuver.exit))
                    .build(),
            )
        }
        return ListTemplate.Builder()
            .setTitle(T.nav.turns)
            .setHeaderAction(Action.BACK)
            .setSingleList(list.build())
            .build()
    }

    /** As many rows as the car allows in a list. */
    private fun limit(): Int =
        if (carContext.carAppApiLevel >= CarAppApiLevels.LEVEL_2) {
            carContext.getCarService(ConstraintManager::class.java).getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST)
        } else {
            DEFAULT_LIMIT
        }

    private companion object {
        /** Hosts before car API 2 don't say; six rows fit every car screen. */
        const val DEFAULT_LIMIT = 6

        /** At most this often the distances are redrawn, ms. */
        const val REFRESH_MS = 2000L
    }
}
