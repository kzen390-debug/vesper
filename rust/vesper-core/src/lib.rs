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
        eng.publish_direct(
            "John 3:16".into(),
            "KJV".into(),
            "For God so loved the world".into(),
            "SCRIPTURE".into(),
        );
        eng.set_preview(
            "Psalm 23:1".into(),
            "KJV".into(),
            "The LORD is my shepherd".into(),
            "SCRIPTURE".into(),
        );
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
        let sid = eng.upsert_choir_song(
            "".into(),
            "How Great Thou Art".into(),
            "Bb Major".into(),
            76,
            "https://youtu.be/example".into(),
        );
        eng.add_choir_track(
            &sid,
            "Tenor".into(),
            "Tenor Practice.mp3".into(),
            "/data/tenor.mp3".into(),
            "https://example.com/tenor.mp3".into(),
        );
        eng.add_choir_track(
            &sid,
            "Bass".into(),
            "Bass Practice.mp3".into(),
            "/data/bass.mp3".into(),
            "".into(),
        );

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

    #[test]
    fn test_choirsync_pairing_approval_and_revocation() {
        use super::choirsync::{
            approve_member, authorize_member, handle_join_request, remove_member,
            rotate_pairing_code, AuthError, ChoirSyncSession, MemberApproval, MEMBER_TOKEN_TTL_MS,
            PAIRING_CODE_TTL_MS,
        };

        let mut sess = ChoirSyncSession::default();
        let now = 1_700_000_000_000u64;
        let code = rotate_pairing_code(&mut sess, now);
        assert_eq!(code.len(), 6);

        // Wrong code rejected
        assert!(handle_join_request(
            &mut sess,
            "m1".into(),
            "Alice".into(),
            "Soprano".into(),
            "000000",
            None,
            now
        )
        .is_err());

        // Expired code rejected
        assert!(handle_join_request(
            &mut sess,
            "m1".into(),
            "Alice".into(),
            "Soprano".into(),
            &code,
            None,
            now + PAIRING_CODE_TTL_MS + 1
        )
        .is_err());

        // Valid code creates Pending member and token
        let outcome = handle_join_request(
            &mut sess,
            "m1".into(),
            "Alice".into(),
            "Soprano".into(),
            &code,
            None,
            now + 1000,
        )
        .unwrap();
        assert_eq!(outcome.approval, MemberApproval::Pending);
        assert_eq!(outcome.token.len(), 32);

        // Pending member cannot access protected endpoints yet
        assert_eq!(
            authorize_member(&sess, &outcome.token, now + 2000).unwrap_err(),
            AuthError::PendingApproval
        );

        // Host approves member
        assert!(approve_member(&mut sess, "m1"));
        let member = authorize_member(&sess, &outcome.token, now + 3000).unwrap();
        assert_eq!(member.id, "m1");
        assert_eq!(member.assigned_role, "Soprano");

        // Seamless reconnect with valid token succeeds even without pairing code
        let reconnected = handle_join_request(
            &mut sess,
            "m1".into(),
            "Alice".into(),
            "Soprano".into(),
            "",
            Some(&outcome.token),
            now + 4000,
        )
        .unwrap();
        assert_eq!(reconnected.approval, MemberApproval::Approved);

        // Expired token rejected
        assert_eq!(
            authorize_member(
                &sess,
                &reconnected.token,
                now + 4000 + MEMBER_TOKEN_TTL_MS + 1
            )
            .unwrap_err(),
            AuthError::Unauthorized
        );

        // Revocation via remove_member immediately invalidates token
        assert!(remove_member(&mut sess, "m1"));
        assert_eq!(
            authorize_member(&sess, &reconnected.token, now + 5000).unwrap_err(),
            AuthError::Unauthorized
        );
    }

    #[test]
    fn test_lan_token_verification() {
        use super::lan_server::{generate_lan_token, verify_lan_token};
        let tok = generate_lan_token();
        assert_eq!(tok.len(), 8);
        assert!(verify_lan_token(&tok, Some(&tok)));
        assert!(verify_lan_token(&tok, Some(&tok.to_lowercase())));
        assert!(!verify_lan_token(&tok, Some("WRONG123")));
        assert!(!verify_lan_token(&tok, None));
        assert!(!verify_lan_token("", Some("ANYTHING")));
    }

    #[test]
    fn test_choirsync_maintenance_rotates_code_and_prunes_stale_members() {
        use super::choirsync::{
            handle_join_request, maintain_host_session, rotate_pairing_code, ChoirSyncSession,
            MemberApproval, PAIRING_CODE_TTL_MS, STALE_MEMBER_TTL_MS,
        };

        let mut sess = ChoirSyncSession {
            mode: "HOST".into(),
            ..ChoirSyncSession::default()
        };
        let now = 1_700_000_000_000u64;
        let code1 = rotate_pairing_code(&mut sess, now);

        let joined = handle_join_request(
            &mut sess,
            "m-pending".into(),
            "Ben".into(),
            "Tenor".into(),
            &code1,
            None,
            now + 500,
        )
        .unwrap();
        assert_eq!(joined.approval, MemberApproval::Pending);

        // Pending member can reconnect with their token even without re-entering code
        let rejoined = handle_join_request(
            &mut sess,
            "m-pending".into(),
            "Ben".into(),
            "Tenor".into(),
            "",
            Some(&joined.token),
            now + 1000,
        )
        .unwrap();
        assert_eq!(rejoined.approval, MemberApproval::Pending);

        // Maintenance after stale TTL prunes disconnected member
        maintain_host_session(&mut sess, now + 1000 + STALE_MEMBER_TTL_MS + 1);
        assert!(sess.members.is_empty());

        // Maintenance after pairing TTL auto-rotates code
        let after_ttl = now + PAIRING_CODE_TTL_MS + 10;
        maintain_host_session(&mut sess, after_ttl);
        assert_eq!(sess.pairing_code.len(), 6);
        assert!(sess.pairing_code_expires_ms > after_ttl);
    }
}
