package app.votify.mobile.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServiceAccountImporterTest {

    @Test
    fun extractPathfinderHashesFromJsParsesAllKnownOperations() {
        val sampleJs = """
            let E6=new a1.l("profileAttributes","query","08ffb4730af3746e04a8301396f20875dbbce10c75243803091a9274eacc8ac0",null);
            let pC=new a1.l("libraryV3","query","83c39c86ce0bd2f045ba068154ef1bf7a75483951fa1c7f1bf28a77b9540f38c",null);
            let mx=new a1.l("fetchPlaylist","query","9d10e82a075b6d371a5a8161fc8b1b802ca55971d52bb79d127a0251a432c57e",null);
            let pY=new a1.l("fetchLibraryTracks","query","087278b20b743578a6262c2b0b4bcd20d879c503cc359a2285baf083ef944240",null);
        """.trimIndent()

        val hashes = ServiceAccountImporter.extractPathfinderHashesFromJs(sampleJs)

        assertEquals(4, hashes.size)
        assertEquals("08ffb4730af3746e04a8301396f20875dbbce10c75243803091a9274eacc8ac0", hashes["profileAttributes"])
        assertEquals("83c39c86ce0bd2f045ba068154ef1bf7a75483951fa1c7f1bf28a77b9540f38c", hashes["libraryV3"])
        assertEquals("9d10e82a075b6d371a5a8161fc8b1b802ca55971d52bb79d127a0251a432c57e", hashes["fetchPlaylist"])
        assertEquals("087278b20b743578a6262c2b0b4bcd20d879c503cc359a2285baf083ef944240", hashes["fetchLibraryTracks"])
    }

    @Test
    fun parseSpotifyPathfinderProfileExtractsNameHandleAndLargestAvatar() {
        val json = """
            {
              "data": {
                "me": {
                  "profile": {
                    "uri": "spotify:user:ExieUser-123",
                    "username": "ExieUser-123",
                    "name": "Exie",
                    "avatar": {
                      "sources": [
                        { "url": "https://i.scdn.co/image/small", "width": 64, "height": 64 },
                        { "url": "https://i.scdn.co/image/large", "width": 640, "height": 640 }
                      ]
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val profile = ServiceAccountImporter.parseSpotifyPathfinderProfile(json)

        assertNotNull(profile)
        assertEquals("Exie", profile!!.displayName)
        assertEquals("exieuser123", profile.handle)
        assertEquals("https://i.scdn.co/image/large", profile.avatarUrl)
    }

    @Test
    fun parseSpotifyPathfinderProfilePrefersSocialHandleOverOpaqueId() {
        val json = """
            {
              "data": {
                "me": {
                  "profile": {
                    "uri": "spotify:user:31abcdefg2hijklmnop34qrstuvw",
                    "username": "31abcdefg2hijklmnop34qrstuvw",
                    "socialHandle": "Exie_Official",
                    "name": "Экси",
                    "avatar": { "sources": [] }
                  }
                }
              }
            }
        """.trimIndent()

        val profile = ServiceAccountImporter.parseSpotifyPathfinderProfile(json)

        assertNotNull(profile)
        assertEquals("Экси", profile!!.displayName)
        assertEquals("exie_official", profile.handle)
    }

    @Test
    fun parseSpotifyPathfinderProfileFallsBackToTransliteratedNameForOpaqueUsername() {
        val json = """
            {
              "data": {
                "me": {
                  "profile": {
                    "uri": "spotify:user:31x9k2m8p4q7r1v5w8z2a6c9e4g7",
                    "username": "31x9k2m8p4q7r1v5w8z2a6c9e4g7",
                    "name": "Экси Музыка",
                    "avatar": { "sources": [] }
                  }
                }
              }
            }
        """.trimIndent()

        val profile = ServiceAccountImporter.parseSpotifyPathfinderProfile(json)

        assertNotNull(profile)
        assertEquals("Экси Музыка", profile!!.displayName)
        assertEquals("eksi_muzyka", profile.handle)
    }

    @Test
    fun parseSpotifyPathfinderPlaylistTracksSupportsItemV3Fallback() {
        val json = """
            {
              "data": {
                "playlistV2": {
                  "content": {
                    "totalCount": 1,
                    "items": [
                      {
                        "itemV3": {
                          "__typename": "EntityResponseWrapper",
                          "_uri": "spotify:track:v3TrackId999",
                          "data": {
                            "__typename": "Entity",
                            "uri": "spotify:track:v3TrackId999",
                            "entityTypeTrait": { "type": "ENTITY_TYPE_TRACK" },
                            "identityTrait": {
                              "name": "Blinding Lights",
                              "contributors": {
                                "items": [
                                  { "name": "The Weeknd" }
                                ]
                              }
                            },
                            "visualIdentityTrait": {
                              "squareCoverImage": {
                                "image": {
                                  "data": {
                                    "sources": [
                                      { "url": "https://i.scdn.co/image/wknd640", "width": 640, "height": 640 }
                                    ]
                                  }
                                }
                              }
                            },
                            "consumptionExperienceTrait": {
                              "duration": { "seconds": 200, "nanoSeconds": 0 }
                            }
                          }
                        }
                      }
                    ]
                  }
                }
              }
            }
        """.trimIndent()

        val page = ServiceAccountImporter.parseSpotifyPathfinderPlaylistTracks(json)

        assertEquals(1, page.totalCount)
        assertEquals(1, page.tracks.size)
        val t = page.tracks[0]
        assertEquals("sp_v3TrackId999", t.id)
        assertEquals("Blinding Lights", t.title)
        assertEquals("The Weeknd", t.artist)
        assertEquals(200, t.duration)
        assertEquals("https://i.scdn.co/image/wknd640", t.cover)
    }

    @Test
    fun extractPathfinderErrorMessageReadsFirstError() {
        val json = """
            {
              "data": null,
              "errors": [
                { "message": "Variable \"includeEpisodeContentRatingsV2\" was not provided." }
              ]
            }
        """.trimIndent()

        assertEquals(
            "Variable \"includeEpisodeContentRatingsV2\" was not provided.",
            ServiceAccountImporter.extractPathfinderErrorMessage(json),
        )
    }

    @Test
    fun parseSpotifyPathfinderLibraryPlaylistsFiltersOutNonPlaylistsAndEpisodes() {
        val json = """
            {
              "data": {
                "me": {
                  "libraryV3": {
                    "__typename": "LibraryPage",
                    "totalCount": 3,
                    "items": [
                      {
                        "item": {
                          "__typename": "UnknownTypeWrapper",
                          "_uri": "spotify:collection:tracks"
                        }
                      },
                      {
                        "item": {
                          "__typename": "PlaylistResponseWrapper",
                          "_uri": "spotify:playlist:37i9dQZF1EY56PQjZ4R3",
                          "data": {
                            "__typename": "Playlist",
                            "uri": "spotify:playlist:37i9dQZF1EY56PQjZ4R3",
                            "name": "Your Episodes"
                          }
                        }
                      },
                      {
                        "item": {
                          "__typename": "PlaylistResponseWrapper",
                          "_uri": "spotify:playlist:abc123",
                          "data": {
                            "__typename": "Playlist",
                            "uri": "spotify:playlist:abc123",
                            "name": "Night Drive"
                          }
                        }
                      }
                    ]
                  }
                }
              }
            }
        """.trimIndent()

        val page = ServiceAccountImporter.parseSpotifyPathfinderLibraryPlaylists(json)

        assertFalse(page.invalidFilter)
        assertEquals(3, page.totalCount)
        assertEquals(1, page.playlists.size)
        assertEquals("spotify:playlist:abc123", page.playlists[0].uri)
        assertEquals("Night Drive", page.playlists[0].name)
    }

    @Test
    fun parseSpotifyPathfinderLibraryPlaylistsDetectsInvalidFilter() {
        val json = """
            {
              "data": {
                "me": {
                  "libraryV3": {
                    "__typename": "LibraryInvalidFilterIdError",
                    "invalidFilterId": "Playlists"
                  }
                }
              }
            }
        """.trimIndent()

        val page = ServiceAccountImporter.parseSpotifyPathfinderLibraryPlaylists(json)

        assertTrue(page.invalidFilter)
        assertTrue(page.playlists.isEmpty())
    }

    @Test
    fun parseSpotifyPathfinderPlaylistTracksExtractsTracks() {
        val json = """
            {
              "data": {
                "playlistV2": {
                  "content": {
                    "totalCount": 2,
                    "items": [
                      {
                        "itemV2": {
                          "__typename": "TrackResponseWrapper",
                          "data": {
                            "__typename": "Track",
                            "uri": "spotify:track:3sK8wGT43QFpWrvNQsrQya",
                            "name": "DtMF",
                            "trackDuration": { "totalMilliseconds": 237117 },
                            "artists": {
                              "items": [
                                { "profile": { "name": "Bad Bunny" } },
                                { "profile": { "name": "Guest" } }
                              ]
                            },
                            "albumOfTrack": {
                              "coverArt": {
                                "sources": [
                                  { "url": "https://i.scdn.co/image/300", "width": 300, "height": 300 },
                                  { "url": "https://i.scdn.co/image/640", "width": 640, "height": 640 }
                                ]
                              }
                            }
                          }
                        }
                      },
                      {
                        "itemV2": {
                          "__typename": "EpisodeResponseWrapper",
                          "data": { "__typename": "Episode", "name": "Podcast Ep" }
                        }
                      }
                    ]
                  }
                }
              }
            }
        """.trimIndent()

        val page = ServiceAccountImporter.parseSpotifyPathfinderPlaylistTracks(json)

        assertEquals(2, page.totalCount)
        assertEquals(1, page.tracks.size)
        val t = page.tracks[0]
        assertEquals("sp_3sK8wGT43QFpWrvNQsrQya", t.id)
        assertEquals("DtMF", t.title)
        assertEquals("Bad Bunny, Guest", t.artist)
        assertEquals(237, t.duration)
        assertEquals("https://i.scdn.co/image/640", t.cover)
    }

    @Test
    fun parseSpotifyPathfinderLikedTracksExtractsTracksWithDurationField() {
        val json = """
            {
              "data": {
                "me": {
                  "library": {
                    "tracks": {
                      "totalCount": 1,
                      "items": [
                        {
                          "addedAt": { "isoString": "2026-10-01T10:00:00Z" },
                          "track": {
                            "_uri": "spotify:track:likedTrack123",
                            "data": {
                              "__typename": "Track",
                              "name": "Midnight City",
                              "duration": { "totalMilliseconds": 243000 },
                              "artists": {
                                "items": [
                                  { "profile": { "name": "M83" } }
                                ]
                              },
                              "albumOfTrack": {
                                "coverArt": {
                                  "sources": [
                                    { "url": "https://i.scdn.co/image/m83", "width": 300, "height": 300 }
                                  ]
                                }
                              }
                            }
                          }
                        }
                      ]
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val page = ServiceAccountImporter.parseSpotifyPathfinderLikedTracks(json)

        assertEquals(1, page.totalCount)
        assertEquals(1, page.tracks.size)
        val t = page.tracks[0]
        assertEquals("sp_likedTrack123", t.id)
        assertEquals("Midnight City", t.title)
        assertEquals("M83", t.artist)
        assertEquals(243, t.duration)
        assertEquals("https://i.scdn.co/image/m83", t.cover)
    }
}
