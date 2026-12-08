pub mod bible;
pub mod engine;
pub mod jni_bridge;
pub mod lan_server;
pub mod updater;

#[cfg(test)]
mod tests {
    use super::bible::{builtin_verses, paginate_text, search_verses};
    use super::engine::{OutputStatus, VesperEngine};
    use super::updater::is_newer_version;

    #[test]
    fn test_bible_search_and_filter() {
        let verses = builtin_verses();
        let kjv = search_verses(&verses, "shepherd", "KJV");
        assert_eq!(kjv.len(), 1);
        assert_eq!(kjv[0].reference, "Psalm 23:1-3");

        let hil = search_verses(&verses, "Dios", "HIL");
        assert!(!hil.is_empty());
        assert!(hil.iter().all(|v| v.translation == "HIL"));
    }

    #[test]
    fn test_lossless_pagination_scale() {
        let text = "The LORD is my shepherd; I shall not want. He maketh me to lie down in green pastures: he leadeth me beside the still waters. He restoreth my soul: he leadeth me in the paths of righteousness for his name's sake.";
        let p70 = paginate_text(text, 70);
        let p160 = paginate_text(text, 160);
        assert!(p160.len() >= p70.len());
        assert_eq!(p160.join(" "), text);
    }

    #[test]
    fn test_preview_never_mutates_live_snapshot() {
        let mut eng = VesperEngine::new(None);
        eng.publish_direct("John 3:16".into(), "KJV".into(), "For God so loved the world".into(), "SCRIPTURE".into());
        eng.set_preview("Psalm 23:1".into(), "KJV".into(), "The LORD is my shepherd".into(), "SCRIPTURE".into());
        eng.save_sermon_note("Draft".into(), "Private sermon outline".into());

        let snap = eng.live_snapshot();
        assert_eq!(snap.status, OutputStatus::Live);
        assert_eq!(snap.slide.unwrap().title, "John 3:16");
    }

    #[test]
    fn test_blackout_and_restore_preserves_slide() {
        let mut eng = VesperEngine::new(None);
        eng.publish_direct("Psalm 46:10".into(), "KJV".into(), "Be still, and know that I am God".into(), "SCRIPTURE".into());
        eng.toggle_blackout();
        assert_eq!(eng.live_snapshot().status, OutputStatus::Blackout);
        eng.toggle_blackout();
        assert_eq!(eng.live_snapshot().status, OutputStatus::Live);
        assert_eq!(eng.live_snapshot().slide.unwrap().title, "Psalm 46:10");
    }

    #[test]
    fn test_hymn_remove_and_undo() {
        let mut eng = VesperEngine::new(None);
        let initial = eng.ui_state().hymns.len();
        let target_id = eng.ui_state().hymns[0].id.clone();
        eng.remove_hymn(&target_id);
        assert_eq!(eng.ui_state().hymns.len(), initial - 1);
        assert!(eng.ui_state().can_undo_hymn);
        eng.undo_remove_hymn();
        assert_eq!(eng.ui_state().hymns.len(), initial);
    }

    #[test]
    fn test_atomic_persistence_sha256() {
        let dir = std::env::temp_dir().join("vesper_core_test_state");
        let _ = std::fs::remove_dir_all(&dir);
        {
            let mut eng = VesperEngine::new(Some(dir.clone()));
            eng.set_scale_percent(130);
            eng.save_sermon_note("Title".into(), "Body".into());
            assert!(!eng.ui_state().state_sha256.is_empty());
        }
        {
            let eng2 = VesperEngine::new(Some(dir.clone()));
            assert_eq!(eng2.live_snapshot().scale_percent, 130);
            assert_eq!(eng2.ui_state().sermon_note.title, "Title");
        }
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn test_semver_compare() {
        assert!(is_newer_version("1.0.1", "v1.0.2"));
        assert!(is_newer_version("1.0.9", "1.1.0"));
        assert!(!is_newer_version("1.0.2", "v1.0.2"));
        assert!(!is_newer_version("1.2.0", "1.1.9"));
    }
}
