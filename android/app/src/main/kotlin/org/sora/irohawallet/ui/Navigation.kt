package org.sora.irohawallet.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import org.sora.irohawallet.design.generated.WalletFeature

/** What a debug build of the sample app may be asked to open. */
data class LaunchOptions(
    val screen: String? = null,
    val theme: String? = null,
    val language: String? = null,
    val isEmpty: Boolean = false,
    /** The main network, with another identity than the one this device knows. */
    val isRestarted: Boolean = false,
)

/** One place in the app: a feature, or the list of the rest of them on a phone. */
sealed interface Place {
    data class Feature(val feature: WalletFeature) : Place
    data object More : Place

    val key: String get() = if (this is Feature) feature.id else "more"

    companion object {
        fun forKey(key: String?): Place? =
            if (key == "more") More else WalletFeature.entries.firstOrNull { it.id == key }?.let(::Feature)
    }
}

/** The places visited, wallet first. Choosing a tab starts again from the wallet. */
class Navigator(start: List<Place>) {
    var places by mutableStateOf(start)
        private set

    val current: Place get() = places.last()
    val canGoBack: Boolean get() = places.size > 1

    fun open(feature: WalletFeature) = open(Place.Feature(feature))

    fun open(place: Place) {
        places = places.takeWhile { it != place } + place
    }

    fun select(place: Place) {
        places = listOf(HOME, place).distinct()
    }

    fun back() {
        if (canGoBack) places = places.dropLast(1)
    }

    companion object {
        val HOME = Place.Feature(WalletFeature.Wallet)

        val Saver = listSaver<Navigator, String>(
            save = { navigator -> navigator.places.map { it.key } },
            restore = { keys -> Navigator(keys.mapNotNull(Place::forKey).ifEmpty { listOf(HOME) }) },
        )
    }
}

@Composable
fun rememberNavigator(startScreen: String?): Navigator = rememberSaveable(saver = Navigator.Saver) {
    Navigator(listOfNotNull(Navigator.HOME, Place.forKey(startScreen)).distinct())
}
