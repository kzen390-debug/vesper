pub mod bible;
pub mod choirsync;
pub mod engine;
pub mod ingest;
pub mod jni_bridge;
pub mod lan_server;
pub mod updater;

#[cfg(test)]
mod tests {
    use super::bible::{builtin_verses, paginate_text, parse_quick_reference, search_verses};
    use super::engine::{OutputStatus, VesperEngine};
    use super::updater::is_newer_version;

    #[test]
    fn test_quick_reference_parser() {
        let r1 = parse_quick_reference("John 3:16-18").unwrap();
        assert_eq!(r1.book_query, "john");
        assert_eq!(r1.chapter, 3);
        assert_eq!(r1.verse_start, Some(16));
        assert_eq!(r1.verse_end, Some(18));

        let r2 = parse_quick_reference("1 John 4:8").unwrap();
        assert_eq!(r2.book_query, "1 john");
        assert_eq!(r2.chapter, 4);
        assert_eq!(r2.verse_start, Some(8));

        let verses = builtin_verses();
        let found = search_verses(&verses, "Rom 8:28", "KJV");
        assert_eq!(found.len(), 1);
        assert_eq!(found[0].reference, "Romans 8:28");
    }

    #[test]
    fn test_lossless_pagination_scale() {
        let text = "The LORD is my shepherd; I shall not want. He maketh me to lie down in green pastures: he leadeth me beside the still waters.";
        let p160 = paginate_text(text, 160);
        assert_eq!(p160.join(" "), text);
    }

    #[test]
    fn test_preview_logo_blackout_isolation() {
        let mut eng = VesperEngine::new(None);
        eng.publish_direct("John 3:16".into(), "KJV".into(), "For God so loved the world".into(), "SCRIPTURE".into());
        eng.set_preview("Psalm 23:1".into(), "KJV".into(), "The LORD is my shepherd".into(), "SCRIPTURE".into());
        assert_eq!(eng.live_snapshot().slide.unwrap().title, "John 3:16");

        eng.set_output_mode("LOGO");
        assert_eq!(eng.live_snapshot().status, OutputStatus::Logo);
        eng.set_output_mode("BLACKOUT");
        assert_eq!(eng.live_snapshot().status, OutputStatus::Blackout);
        eng.set_output_mode("LIVE");
        assert_eq!(eng.live_snapshot().status, OutputStatus::Live);
        assert_eq!(eng.live_snapshot().slide.unwrap().title, "John 3:16");
    }

    #[test]
    fn test_choirsync_songs_and_vocal_parts() {
        let mut eng = VesperEngine::new(None);
        let sid = eng.upsert_choir_song("".into(), "How Great Thou Art".into(), "Bb Major".into(), 76, "https://youtu.be/example".into());
        eng.add_choir_track(&sid, "Tenor".into(), "Tenor Practice.mp3".into(), "/data/tenor.mp3".into(), "https://example.com/tenor.mp3".into());
        eng.add_choir_track(&sid, "Bass".into(), "Bass Practice.mp3".into(), "/data/bass.mp3".into(), "".into());

        let st = eng.ui_state();
        let song = st.choir_songs.iter().find(|s| s.id == sid).unwrap();
        assert_eq!(song.tracks.len(), 2);
        assert_eq!(song.tracks[0].role, "Tenor");
        assert_eq!(song.tracks[1].role, "Bass");
    }

    #[test]
    fn test_semver_compare() {
        assert!(is_newer_version("1.0.1", "v2.0.0"));
        assert!(!is_newer_version("2.0.0", "v2.0.0"));
    }
}
