package id.resonansi.player;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

public class MusicLibraryTest {
    @Test
    public void groupsByNameAndKeepsSameNamedAlbumsApart() {
        List<MusicLibrary.Song> songs = Arrays.asList(
                new MusicLibrary.Song(1, "A", "zeta", "Hits", 10, "Music/a", null),
                new MusicLibrary.Song(2, "B", "Alfa", "Hits", 11, "Music/a", "Pop"),
                new MusicLibrary.Song(3, "C", "Alfa", "Hits", 10, "Music/b", "Pop"));

        List<MusicLibrary.Group> artists = MusicLibrary.group(songs, MusicLibrary.ARTISTS);
        assertEquals("Alfa", artists.get(0).name);
        assertEquals(2, artists.get(0).songs.size());
        assertEquals(2, MusicLibrary.group(songs, MusicLibrary.ALBUMS).size());
        assertEquals(2, MusicLibrary.group(songs, MusicLibrary.FOLDERS).size());
        assertEquals("Tidak diketahui", MusicLibrary.group(songs, MusicLibrary.GENRES).get(1).name);
    }
}
