# Daily Mix — offline recommendation algorithm

Rovia's personalized mixes (Daily Mix and "<Genre> for You") are generated
fully offline from data already stored in Room. No network, no ML model,
no new dependency.

## Mixes

| Mix | Key | Content |
| --- | --- | --- |
| Daily Mix | `daily:<date>:<bucket>` | Favourites + discovery across the whole library |
| Genre mix | `genre:<identityKey>:<date>:<bucket>` | Top tracks of one genre + similar tracks |

Home shows Daily Mix first, then the top 4 genres by play affinity.
A genre mix is hidden when it has fewer than 5 tracks. The mix
size is 25 tracks (`MixEngine.MIX_SIZE`). On Home the mixes sit below
Recently Added as an adaptive grid: plain artwork on top with the title,
subtitle and track count directly below it, no card background, not a
carousel. The grid picks as many columns as fit at the carousel
width or wider, and the items stretch to fill each row, so portrait
stays 2 columns a little wider than the carousel while landscape and
tablets fit more at the same size, with no leftover space on the
right.

## Time buckets

A day is split into four buckets: Morning 06–12, Afternoon 12–17, Evening
17–22, Night 22–06. A mix is frozen inside its (date, bucket) window and
regenerates when the bucket rolls over, so each part of the day gets its
own list. Regeneration only changes the Home list;
the active playback queue is never interrupted.

## Signals

Per track, from `playback_track_events` (90-day window):

- **Decayed qualified plays**: each qualified play scores 1.0, each
  unqualified play 0.25, multiplied by `0.5 ^ (ageDays / 30)` (30-day
  half-life). Old plays fade; yesterday's plays weigh far more than last
  month's.
- **Decayed listened minutes**: heard duration, same decay, weight 0.1,
  capped at 2.0.
- **Like**: +3.0 flat. Likes are also similarity seeds for discovery.
- **Playlist membership**: +1.0 per playlist, capped at 2.0. Membership is
  an endorsement; co-membership is similarity.
- **Artist affinity**: the decayed play score of an artist's tracks,
  normalized by the top artist, weight 0.5. Same for genre affinity.
  An unplayed track by an artist similar to a favourite artist gets
  the same weight through the similarity boost below, so discovery is
  driven by artists, not by broad genre tags.
- **Artist similarity**: two artists are similar when they share the
  listener's distinctive genres. Each genre is weighted by its IDF
  over the library (`ln(totalTracks / tracksWithGenre)`), so sharing a
  rare sub-genre like melodic dubstep counts far more than sharing a
  common tag like pop. Similarity is the share of the reference
  artist's weighted genres the candidate also covers, from 0.0 to 1.0.
  The boost for a track is the best similarity to any of the top 10
  artists, times that artist's normalized affinity, capped at the same
  0.5 weight as artist affinity. An Illenium fan therefore discovers
  Nurko and Said The Sky, not a random artist that merely shares a
  broad genre.
- **Discovery gate**: an unplayed track is discovery-eligible only
  when its artist is played, or similar to a favourite artist
  (similarity >= 0.25), or when the track itself is liked or sits in a
  playlist. A track by a stranger artist that only shares a broad
  genre is not discovery, it is noise: it never enters the discovery
  slots, and only fills a mix as a last resort when the personal pool
  cannot fill it. The gate applies to Daily Mix and genre mixes; the
  cold-start path has no history to learn from and stays ungated.
- **Era**: the taste year is the play-weighted average release year of the
  top 20 tracks. Era similarity is 1.0 for the same year, 0.7 for ±1,
  0.4 for ±2, 0.15 for the same decade, 0 otherwise, and 0.5 when the year
  is unknown. The era factor is `0.6 + 0.4 * similarity`: a soft factor,
  never a hard filter. Only the release year is used; recording date and
  original release date are not stored in Room.
- **Time-bucket affinity**: the share of a track's qualified plays in the
  current bucket (falling back to its best genre, then to the global habit).
  The time factor is `0.75 + 0.25 * clamp(affinity / 0.25, 0, 2)`: neutral
  is 1.0, a strong bucket habit is 1.25, no habit in this bucket is 0.75.

Final score:

```
score = (play + listen + like + playlist + artistAffinity + genreAffinity)
        * eraFactor * timeFactor
```

## Selection

- **Favourites/discovery split**: 60% favourites (tracks with at least one
  qualified play), 40% discovery (zero qualified plays, ranked by artist
  and genre affinity + era, gated to personal discovery only). If either
  pool is short, the other fills in, then the personal ranked list, then
  liked and recently added tracks, and only then the ungated ranked list
  as a last resort.
- **Diversity**: at most 3 tracks per artist in a mix.
- **Recency exclusion**: tracks with a qualified play in the last 2 hours
  are skipped in the first pass, then allowed as filler.
- **Overlap penalty**: tracks from the previous bucket's mix of the same
  type score ×0.5, so consecutive mixes feel fresh without banning
  favourites.
- **Cold start**: with fewer than 10 qualified plays in the window, the
  mix is liked tracks (most recently liked first), then recently added,
  then the rest in a shuffle seeded by (date, bucket).

## Mix keys

A mix key is `daily:<date>:<bucket>` or
`genre:<identityKey>:<date>:<bucket>`. The parser reads the date and
bucket from the last two segments and takes everything in between as
the id, because a genre identity key itself carries a `genre:` prefix,
so a genre key has five segments; a fixed four-way split returned null
for every genre mix and no genre mix was ever built.

Genre mixes are picked by `topGenres`: affinity first, library size as
the tiebreak, so with no history the biggest genres in the library win
instead of whichever genre the database listed first.

## Storage and stability

- `mixes` + `mix_tracks` tables, registered in `RoviaDatabase` at version 1.
  Schema changes are free during development: Vall uninstalls before
  installing a new build, so no migration exists. `RoviaDatabaseFactory`
  has no `fallbackToDestructiveMigration`; after any schema change the app
  will not open until uninstalled, and uninstalling wipes play history.
- A stored mix is reused while its (date, bucket) window is current and
  its source fingerprint matches. The fingerprint is
  `L<likeCount>:<maxLikedAt>|P<playlistCount>:<maxPlaylistUpdatedAt>|T<trackCount>:<maxTrackUpdatedAt>`.
  Likes, playlist changes, and new or removed tracks regenerate the mix;
  new plays do not, so listening never shakes the list. Today's listening
  shapes tomorrow's mix through the decayed scores.
- Mixes older than 7 days are deleted when Home loads.
- The last Home card list is also cached in memory, keyed by (date,
  bucket, fingerprint). An unchanged refresh returns the cached cards
  without re-reading the catalog, and the fingerprint is computed once
  per load instead of once per mix.
- The mix detail page shows the snapshot it opened with; the stored mix
  never live-updates underneath the user.

## Save as playlist

The `+` circle on MixPage creates a real playlist from the mix's track
list, in order, named `<Mix title> - <date>` (for example
`Daily Mix - 30 Nov 2026`), with a counter on collision. The saved copy is
a frozen snapshot; the Home mix keeps updating independently. A snackbar
confirms the save with a "View" action that opens the playlist.

## Tuning

All weights, thresholds, and bucket boundaries are constants at the top
of `MixEngine`. Session co-occurrence
(tracks often played together) is the planned next signal; it is not
implemented yet.
