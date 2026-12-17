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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The turns ahead while navigating, as a list on the car's screen: each turn's arrow, what to do
 * and how far after the one before (from here for the next). Closes when navigation ends.
 */
class CarTurnsScreen(carContext: CarContext, private val navigation: CarNavigation) : Screen(carContext) {
    init {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // Not at every fix: when the next turn or the roads' names change.
                NavigationSession.state.map { Triple(it.active, it.progress?.next, it.roads.size) }.distinctUntilChanged().collect { (active, _, _) ->
                    if (!active) screenManager.remove(this@CarTurnsScreen) else invalidate()
                }
            }
        }
    }

    override fun onGetTemplate(): Template {
        val nav = NavigationSession.state.value
        val list = ItemList.Builder().setNoItemsMessage(T.nav.youHaveArrived)
        val route = nav.route
        if (route != null) {
            val steps = TurnList.ahead(TurnList.steps(route.points, nav.maneuvers), nav.progress?.alongM ?: 0.0)
            for (s in steps.take(limit())) {
                list.addItem(
                    Row.Builder()
                        .setTitle(nav.instruction(s.maneuver))
                        .addText(Fmt.distance(Guidance.rounded(s.gapM).toFloat()))
                        .setImage(navigation.icon(s.maneuver.turn, s.maneuver.exit))
                        .build(),
                )
            }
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
    }
}
