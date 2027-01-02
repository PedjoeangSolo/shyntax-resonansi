package id.resonansi.player;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reads the music on the device and groups it for browsing. */
final class MusicLibrary {
    static final int FOLDERS = 0;
    static final int ALBUMS = 1;
    static final int ARTISTS = 2;
    static final int GENRES = 3;

    static final class Song {
        final long id;
        final String title;
        final String artist;
        final String album;
        final long albumId;
        final String folder;
        final String genre;

        Song(long id, String title, String artist, String album, long albumId, String folder, String genre) {
            this.id = id;
            this.title = orUnknown(title);
            this.artist = orUnknown(artist);
            this.album = orUnknown(album);
            this.albumId = albumId;
            this.folder = orUnknown(folder);
            this.genre = orUnknown(genre);
        }

        Uri uri() {
            return ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id);
        }

        private static String orUnknown(String value) {
            return value == null || value.trim().isEmpty() || MediaStore.UNKNOWN_STRING.equals(value)
                    ? "Tidak diketahui" : value;
        }
    }

    static final class Group {
        final String name;
        final List<Song> songs = new ArrayList<>();

        Group(String name) {
            this.name = name;
        }
    }

    /** Groups keep the order of the songs inside them and are sorted by name. */
    static List<Group> group(List<Song> songs, int category) {
        Map<String, Group> groups = new LinkedHashMap<>();
        for (Song song : songs) {
            String name = category == FOLDERS ? song.folder : category == ALBUMS ? song.album
                    : category == ARTISTS ? song.artist : song.genre;
            // Different albums may share a name.
            String key = category == ALBUMS ? song.albumId + ":" + name : name;
            Group group = groups.get(key);
            if (group == null) {
                group = new Group(name);
                groups.put(key, group);
            }
            group.songs.add(song);
        }
        List<Group> sorted = new ArrayList<>(groups.values());
        Collections.sort(sorted, (first, second) -> first.name.compareToIgnoreCase(second.name));
        return sorted;
    }

    /** Call off the main thread. */
    static List<Song> load(Context context) {
        ContentResolver resolver = context.getContentResolver();
        List<String> columns = new ArrayList<>();
        Collections.addAll(columns, MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.ALBUM_ID);
        String path = Build.VERSION.SDK_INT >= 29
                ? MediaStore.Audio.Media.RELATIVE_PATH : MediaStore.Audio.Media.DATA;
        columns.add(path);
        if (Build.VERSION.SDK_INT >= 30) columns.add(MediaStore.Audio.Media.GENRE);
        Map<Long, String> genres = Build.VERSION.SDK_INT >= 30
                ? Collections.emptyMap() : olderGenres(resolver);
        List<Song> songs = new ArrayList<>();
        try (Cursor cursor = resolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                columns.toArray(new String[0]), MediaStore.Audio.Media.IS_MUSIC + " != 0", null,
                MediaStore.Audio.Media.TITLE + " COLLATE NOCASE")) {
            if (cursor == null) return songs;
            while (cursor.moveToNext()) {
                long id = cursor.getLong(0);
                songs.add(new Song(id, cursor.getString(1), cursor.getString(2), cursor.getString(3),
                        cursor.getLong(4), folder(cursor.getString(5)),
                        Build.VERSION.SDK_INT >= 30 ? cursor.getString(6) : genres.get(id)));
            }
        }
        return songs;
    }

    private static String folder(String path) {
        if (path == null) return null;
        // RELATIVE_PATH is already a directory ending in a slash; DATA is a full file path.
        int end = path.lastIndexOf('/');
        return end > 0 ? path.substring(0, end) : path;
    }

    private static Map<Long, String> olderGenres(ContentResolver resolver) {
        Map<Long, String> result = new HashMap<>();
        try (Cursor genres = resolver.query(MediaStore.Audio.Genres.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.Audio.Genres._ID, MediaStore.Audio.Genres.NAME}, null, null, null)) {
            while (genres != null && genres.moveToNext()) {
                try (Cursor members = resolver.query(
                        MediaStore.Audio.Genres.Members.getContentUri("external", genres.getLong(0)),
                        new String[]{MediaStore.Audio.Genres.Members.AUDIO_ID}, null, null, null)) {
                    while (members != null && members.moveToNext()) {
                        result.put(members.getLong(0), genres.getString(1));
                    }
                }
            }
        }
        return result;
    }
}
