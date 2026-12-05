package com.rovia.music.feature.home

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.rovia.music.data.mediastore.AlbumParser
import com.rovia.music.data.mediastore.AlbumRelease
import com.rovia.music.data.mediastore.CatalogArtworkSelector
import com.rovia.music.data.mediastore.LocalAudioTrack
import com.rovia.music.data.mediastore.MediaStoreAudioRepository
import com.rovia.music.data.mix.HomeMixCard
import com.rovia.music.data.repository.LibraryRepository
import com.rovia.music.data.repository.MixRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val HomeLatestReleasesLimit = 10

data class HomeUiState(
    val recentlyAddedTracks: List<LocalAudioTrack> = emptyList(),
    val isLoading: Boolean = true,
    val loadFailed: Boolean = false,
    val mixCards: List<HomeMixCard> = emptyList(),
    val mixesLoading: Boolean = true,
    val latestReleases: List<AlbumRelease> = emptyList(),
)

// Home keeps its loaded sections in this ViewModel instead of the screen's
// remember state, so switching to Search or Library and back no longer
// wipes the sections and reloads them from empty. The ViewModel lives as
// long as the Home entry stays in its back stack, which outlives the tab
// switch, while the screen itself leaves composition. Refreshes are silent:
// loaded data stays visible and is only replaced when the new data arrives.
class HomeViewModel(
    private val audioRepository: MediaStoreAudioRepository,
    private val libraryRepository: LibraryRepository,
    private val mixRepository: MixRepository,
) : ViewModel() {

    private val mutableState = MutableStateFlow(HomeUiState())
    val state = mutableState.asStateFlow()

    private var hasAudioPermission = false
    private var recentlyAddedJob: Job? = null
    private var mixesJob: Job? = null
    private var lastReleaseTracks: List<LocalAudioTrack> = emptyList()

    init {
        viewModelScope.launch {
            libraryRepository.observeCatalog().collect { catalog ->
                if (catalog.tracks == lastReleaseTracks) return@collect
                lastReleaseTracks = catalog.tracks
                val releases = withContext(Dispatchers.Default) {
                    CatalogArtworkSelector.sortReleasesByRecency(
                        AlbumParser.parse(catalog.tracks)
                    ).take(HomeLatestReleasesLimit)
                }
                mutableState.update { current ->
                    current.copy(latestReleases = releases)
                }
            }
        }
    }

    fun onAudioPermissionChanged(granted: Boolean) {
        if (hasAudioPermission == granted) return
        hasAudioPermission = granted
        if (!granted) {
            recentlyAddedJob?.cancel()
            mixesJob?.cancel()
            mutableState.update {
                it.copy(
                    recentlyAddedTracks = emptyList(),
                    isLoading = false,
                    loadFailed = false,
                    mixCards = emptyList(),
                    mixesLoading = false,
                )
            }
            return
        }
        loadRecentlyAdded()
        loadMixes()
    }

    fun refresh() {
        if (!hasAudioPermission) return
        loadRecentlyAdded()
        loadMixes()
    }

    fun retryRecentlyAdded() {
        loadRecentlyAdded()
    }

    private fun loadRecentlyAdded() {
        recentlyAddedJob?.cancel()
        recentlyAddedJob = viewModelScope.launch {
            val hadTracks = mutableState.value.recentlyAddedTracks.isNotEmpty()
            if (!hadTracks) {
                mutableState.update { it.copy(isLoading = true, loadFailed = false) }
            }
            try {
                val tracks = audioRepository.loadRecentlyAddedTracks()
                mutableState.update {
                    it.copy(
                        recentlyAddedTracks = tracks,
                        isLoading = false,
                        loadFailed = false,
                    )
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                mutableState.update {
                    if (hadTracks) {
                        it.copy(isLoading = false)
                    } else {
                        it.copy(
                            recentlyAddedTracks = emptyList(),
                            isLoading = false,
                            loadFailed = true,
                        )
                    }
                }
            }
        }
    }

    private fun loadMixes() {
        mixesJob?.cancel()
        mixesJob = viewModelScope.launch {
            val hadCards = mutableState.value.mixCards.isNotEmpty()
            if (!hadCards) {
                mutableState.update { it.copy(mixesLoading = true) }
            }
            try {
                val cards = mixRepository.getHomeMixCards()
                mutableState.update { it.copy(mixCards = cards, mixesLoading = false) }
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                Log.w("MixHome", "getHomeMixCards failed", exception)
                mutableState.update { it.copy(mixesLoading = false) }
            }
        }
    }
}

class HomeViewModelFactory(
    private val audioRepository: MediaStoreAudioRepository,
    private val libraryRepository: LibraryRepository,
    private val mixRepository: MixRepository,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (!modelClass.isAssignableFrom(HomeViewModel::class.java)) {
            throw IllegalArgumentException("Unsupported ViewModel: ${modelClass.name}")
        }
        return HomeViewModel(
            audioRepository = audioRepository,
            libraryRepository = libraryRepository,
            mixRepository = mixRepository,
        ) as T
    }
}
