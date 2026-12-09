use flate2::read::GzDecoder;
use serde::{Deserialize, Serialize};
use std::io::Read;

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct ScriptureVerse {
    pub id: String,
    pub translation: String,
    pub reference: String,
    pub book: String,
    pub chapter: u32,
    pub verse: String,
    pub text: String,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ParsedRef {
    pub book_query: String,
    pub chapter: u32,
    pub verse_start: Option<u32>,
    pub verse_end: Option<u32>,
}

static KJV_GZ: &[u8] = include_bytes!("../assets/kjv.tsv.gz");
static TAG_GZ: &[u8] = include_bytes!("../assets/tag.tsv.gz");
static HIL_GZ: &[u8] = include_bytes!("../assets/hil.tsv.gz");
static HYMNS_GZ: &[u8] = include_bytes!("../assets/hymns.tsv.gz");

fn normalize_book_alias(raw: &str) -> String {
    let lower = raw.trim().to_lowercase();
    match lower.as_str() {
        "gen" | "ge" | "gn" => "genesis".into(),
        "ex" | "exo" | "exod" => "exod".into(),
        "lev" | "le" | "lv" => "levit".into(),
        "num" | "nu" | "nm" | "bilang" => "num".into(),
        "deut" | "deu" | "dt" => "deuteronom".into(),
        "josh" | "jos" => "jos".into(),
        "judg" | "jdg" | "hukom" => "judg".into(),
        "rut" | "ru" => "ruth".into(),
        "1 sam" | "1sam" | "1sa" => "1 samuel".into(),
        "2 sam" | "2sam" | "2sa" => "2 samuel".into(),
        "1 kgs" | "1ki" | "1 kings" | "1 hari" => "1 ".into(),
        "2 kgs" | "2ki" | "2 kings" | "2 hari" => "2 ".into(),
        "1 chr" | "1ch" | "1 chron" | "1 cronica" => "1 ".into(),
        "2 chr" | "2ch" | "2 chron" | "2 cronica" => "2 ".into(),
        "ezr" => "ezra".into(),
        "neh" | "ne" => "nehem".into(),
        "est" | "esth" => "est".into(),
        "ps" | "psa" | "psalm" | "psalms" => "psalm".into(),
        "awit" | "mga awit" => "awit".into(),
        "salmo" | "mga salmo" => "salmo".into(),
        "prov" | "pro" | "prv" => "proverb".into(),
        "kaw" | "kawikaan" => "kawikaan".into(),
        "hul" | "hulubaton" => "hulubaton".into(),
        "ecc" | "eccl" => "ecles".into(),
        "sng" | "song" | "sos" => "song".into(),
        "isa" | "is" => "isaia".into(),
        "jer" | "je" => "jerem".into(),
        "lam" | "la" => "lament".into(),
        "ezk" | "eze" | "ezek" => "ezekiel".into(),
        "dan" | "da" => "daniel".into(),
        "hos" | "ho" => "hosea".into(),
        "jol" | "joe" => "joel".into(),
        "amo" | "am" => "amos".into(),
        "oba" | "ob" => "obad".into(),
        "jon" => "jona".into(),
        "mic" | "mi" => "mic".into(),
        "nam" | "nah" => "nahum".into(),
        "hab" => "haba".into(),
        "zep" | "zeph" => "zeph".into(),
        "hag" => "hag".into(),
        "zec" | "zech" => "zec".into(),
        "mal" => "mal".into(),
        "matt" | "mat" | "mt" => "mat".into(),
        "mrk" | "mar" | "mk" => "mar".into(),
        "luk" | "lk" => "luc".into(),
        "jn" | "jhn" | "joh" | "john" => "john".into(),
        "juan" => "juan".into(),
        "act" | "acts" => "acts".into(),
        "gawa" | "mga gawa" => "gawa".into(),
        "binuhatan" => "binuhatan".into(),
        "rom" | "ro" => "rom".into(),
        "1 cor" | "1cor" | "1co" => "1 cor".into(),
        "2 cor" | "2cor" | "2co" => "2 cor".into(),
        "gal" => "gal".into(),
        "eph" | "efeso" => "efes".into(),
        "phil" | "php" | "fil" | "filipos" => "philip".into(),
        "col" => "colos".into(),
        "1 thess" | "1th" | "1 tes" => "1 thes".into(),
        "2 thess" | "2th" | "2 tes" => "2 thes".into(),
        "1 tim" | "1ti" => "1 tim".into(),
        "2 tim" | "2ti" => "2 tim".into(),
        "tit" => "tit".into(),
        "phm" | "phlm" => "philem".into(),
        "heb" => "hebr".into(),
        "jas" | "jam" | "james" => "james".into(),
        "santiago" => "santiago".into(),
        "1 pet" | "1pe" | "1 pedro" => "1 pe".into(),
        "2 pet" | "2pe" | "2 pedro" => "2 pe".into(),
        "1 jn" | "1 john" | "1john" | "1jn" => "1 john".into(),
        "2 jn" | "2 john" | "2john" | "2jn" => "2 john".into(),
        "3 jn" | "3 john" | "3john" | "3jn" => "3 john".into(),
        "jud" | "jude" => "jud".into(),
        "rev" | "re" | "revelation" => "revelation".into(),
        "apoc" | "apocalipsis" => "apocalipsis".into(),
        "pahayag" => "pahayag".into(),
        _ => lower,
    }
}

/// Parses quick references like "John 3:16-18", "Psalm 23", "Rom 8:28", "1 John 4:8".
pub fn parse_quick_reference(input: &str) -> Option<ParsedRef> {
    let s = input.trim();
    if s.is_empty() {
        return None;
    }
    let tokens: Vec<&str> = s.split_whitespace().collect();
    if tokens.len() < 2 {
        return None;
    }
    let last = tokens[tokens.len() - 1];
    let book_raw = tokens[..tokens.len() - 1].join(" ");
    let book_query = normalize_book_alias(&book_raw);

    if let Some((ch_s, vs_s)) = last.split_once(':') {
        let chapter: u32 = ch_s.parse().ok()?;
        if let Some((v1, v2)) = vs_s.split_once('-') {
            let start: u32 = v1.parse().ok()?;
            let end: u32 = v2.parse().ok()?;
            if end < start {
                return None;
            }
            Some(ParsedRef {
                book_query,
                chapter,
                verse_start: Some(start),
                verse_end: Some(end),
            })
        } else {
            let start: u32 = vs_s.parse().ok()?;
            Some(ParsedRef {
                book_query,
                chapter,
                verse_start: Some(start),
                verse_end: Some(start),
            })
        }
    } else {
        let chapter: u32 = last.parse().ok()?;
        Some(ParsedRef {
            book_query,
            chapter,
            verse_start: None,
            verse_end: None,
        })
    }
}

fn decode_tsv_gz(tr: &str, bytes: &[u8], out: &mut Vec<ScriptureVerse>) {
    let mut decoder = GzDecoder::new(bytes);
    let mut text = String::new();
    if decoder.read_to_string(&mut text).is_err() {
        return;
    }
    let tr_lower = tr.to_lowercase();
    for (idx, line) in text.lines().enumerate() {
        let mut parts = line.splitn(4, '\t');
        let Some(book) = parts.next() else { continue };
        let Some(ch_s) = parts.next() else { continue };
        let Some(vs_s) = parts.next() else { continue };
        let Some(body) = parts.next() else { continue };
        let Ok(ch) = ch_s.parse::<u32>() else {
            continue;
        };
        out.push(ScriptureVerse {
            id: format!("{}-{}", tr_lower, idx),
            translation: tr.to_string(),
            reference: format!("{} {}:{}", book, ch, vs_s),
            book: book.to_string(),
            chapter: ch,
            verse: vs_s.to_string(),
            text: body.to_string(),
        });
    }
}

pub fn builtin_verses() -> Vec<ScriptureVerse> {
    let mut verses = Vec::with_capacity(93_000);
    decode_tsv_gz("KJV", KJV_GZ, &mut verses);
    decode_tsv_gz("TAG", TAG_GZ, &mut verses);
    decode_tsv_gz("HIL", HIL_GZ, &mut verses);
    verses
}

fn parse_verse_number(vs: &str) -> Option<u32> {
    let digits: String = vs.chars().take_while(|c| c.is_ascii_digit()).collect();
    digits.parse::<u32>().ok()
}

fn matches_book(book_lower: &str, query: &str) -> bool {
    if book_lower.contains(query) {
        return true;
    }
    // Cross-language matching for common English -> Tagalog / Hiligaynon searches
    match query {
        "psalm" | "psalms" => book_lower.contains("awit") || book_lower.contains("salmo"),
        "proverb" | "proverbs" => {
            book_lower.contains("kawikaan") || book_lower.contains("hulubaton")
        }
        "john" => book_lower == "juan",
        "1 john" => book_lower == "1 juan",
        "2 john" => book_lower == "2 juan",
        "3 john" => book_lower == "3 juan",
        "philip" | "philippians" => book_lower.contains("filipos"),
        "mat" | "matthew" => book_lower.contains("mateo"),
        "acts" => book_lower.contains("gawa") || book_lower.contains("binuhatan"),
        "revelation" => book_lower.contains("apocalipsis") || book_lower.contains("pahayag"),
        "james" => book_lower.contains("santiago"),
        "efes" | "ephesians" => book_lower.contains("ephesians") || book_lower.contains("efeso"),
        "hebr" | "hebrews" => book_lower.contains("hebrew") || book_lower.contains("hebreo"),
        "rom" | "romans" => book_lower.contains("roma"),
        _ => false,
    }
}

pub fn search_verses(
    verses: &[ScriptureVerse],
    query: &str,
    translation: &str,
) -> Vec<ScriptureVerse> {
    let q = query.trim().to_lowercase();
    let tr_raw = translation.trim().to_uppercase();
    // TAB maps cleanly to TAG (Tagalog Ang Dating Biblia 1905)
    let tr = if tr_raw == "TAB" {
        "TAG".to_string()
    } else {
        tr_raw
    };
    let filter_tr = !tr.is_empty() && tr != "ALL";

    // When query is empty, return popular starter worship verses so the tab opens instantaneously
    if q.is_empty() {
        let featured = [
            ("Genesis", 1, 1),
            ("Psalms", 23, 1),
            ("Mga Awit", 23, 1),
            ("Salmo", 23, 1),
            ("Psalms", 46, 1),
            ("Psalms", 100, 4),
            ("Psalms", 119, 105),
            ("Proverbs", 3, 5),
            ("Isaiah", 40, 31),
            ("Isaiah", 41, 10),
            ("Matthew", 11, 28),
            ("John", 3, 16),
            ("Juan", 3, 16),
            ("John", 14, 6),
            ("Romans", 8, 28),
            ("Philippians", 4, 13),
            ("Mga Taga-Filipos", 4, 13),
            ("Filipos", 4, 13),
            ("Hebrews", 11, 1),
            ("1 John", 4, 8),
            ("Revelation", 21, 4),
        ];
        let mut starter = Vec::with_capacity(32);
        for v in verses {
            if filter_tr && v.translation != tr {
                continue;
            }
            if let Some(vn) = parse_verse_number(&v.verse) {
                if featured
                    .iter()
                    .any(|(b, c, n)| v.book == *b && v.chapter == *c && vn == *n)
                {
                    starter.push(v.clone());
                }
            }
        }
        if !starter.is_empty() {
            return starter;
        }
    }

    let parsed = parse_quick_reference(query);

    verses
        .iter()
        .filter(|v| {
            if filter_tr && v.translation != tr {
                return false;
            }
            if let Some(ref pr) = parsed {
                let b_lower = v.book.to_lowercase();
                if matches_book(&b_lower, &pr.book_query) && v.chapter == pr.chapter {
                    if let (Some(vs), Some(ve)) = (pr.verse_start, pr.verse_end) {
                        if let Some(vn) = parse_verse_number(&v.verse) {
                            return vn >= vs && vn <= ve;
                        }
                        return v.verse.contains(&vs.to_string());
                    }
                    return true;
                }
                return false;
            }
            v.reference.to_lowercase().contains(&q)
                || v.book.to_lowercase().contains(&q)
                || v.text.to_lowercase().contains(&q)
        })
        .take(200)
        .cloned()
        .collect()
}

pub fn paginate_text(text: &str, scale_percent: u32) -> Vec<String> {
    let clamped = scale_percent.clamp(70, 160);
    let max_chars: usize = ((220.0 * (100.0 / clamped as f64)).round() as usize).clamp(80, 320);
    let trimmed = text.trim();
    if trimmed.is_empty() {
        return vec![String::new()];
    }
    let mut pages = Vec::new();
    for para in trimmed.split("\n\n") {
        let mut current = String::new();
        for word in para.split_whitespace() {
            let candidate_len = if current.is_empty() {
                word.len()
            } else {
                current.len() + 1 + word.len()
            };
            if candidate_len > max_chars && !current.is_empty() {
                pages.push(current);
                current = word.to_string();
            } else {
                if !current.is_empty() {
                    current.push(' ');
                }
                current.push_str(word);
            }
        }
        if !current.is_empty() {
            pages.push(current);
        }
    }
    if pages.is_empty() {
        pages.push(trimmed.to_string());
    }
    pages
}

pub fn builtin_hymns() -> Vec<(String, String, String, String)> {
    let mut decoder = GzDecoder::new(HYMNS_GZ);
    let mut text = String::new();
    if decoder.read_to_string(&mut text).is_err() {
        return Vec::new();
    }
    let mut out = Vec::with_capacity(420);
    for line in text.lines() {
        let mut parts = line.splitn(4, '\t');
        let Some(id) = parts.next() else { continue };
        let Some(title) = parts.next() else { continue };
        let Some(author) = parts.next() else { continue };
        let Some(body_esc) = parts.next() else {
            continue;
        };
        let body = clean_hymn_body(&body_esc.replace("\\n", "\n"));
        if !title.is_empty() && !body.is_empty() {
            out.push((id.to_string(), title.to_string(), author.to_string(), body));
        }
    }
    out
}

fn is_standalone_verse_marker(line: &str) -> bool {
    let t = line.trim();
    if t.is_empty() {
        return false;
    }
    let stripped = t
        .trim_end_matches(|c: char| c == '.' || c == ')' || c == ':')
        .trim();
    if !stripped.is_empty() && stripped.len() <= 3 && stripped.chars().all(|c| c.is_ascii_digit()) {
        return true;
    }
    let lower = stripped.to_lowercase();
    for prefix in ["verse ", "stanza ", "v"] {
        if let Some(rest) = lower.strip_prefix(prefix) {
            let r = rest.trim();
            if !r.is_empty() && r.len() <= 3 && r.chars().all(|c| c.is_ascii_digit()) {
                return true;
            }
        }
    }
    false
}

fn strip_leading_verse_number(line: &str) -> &str {
    let t = line.trim();
    // Strip "[1] ", "(1) ", "1. ", "1) ", "1: ", or "1 " when followed by a letter/quote
    let bytes = t.as_bytes();
    if bytes.is_empty() {
        return t;
    }
    // Pattern: "[12] text" or "(12) text"
    if (bytes[0] == b'[' || bytes[0] == b'(') && bytes.len() > 3 {
        let close = if bytes[0] == b'[' { b']' } else { b')' };
        if let Some(pos) = bytes[1..bytes.len().min(5)]
            .iter()
            .position(|&c| c == close)
        {
            let num_part = &t[1..1 + pos];
            if !num_part.is_empty() && num_part.chars().all(|c| c.is_ascii_digit()) {
                return t[2 + pos..].trim_start();
            }
        }
    }
    // Pattern: "1. text", "2) text", "1: text", or "1 Text"
    let mut d = 0usize;
    while d < bytes.len() && d < 3 && bytes[d].is_ascii_digit() {
        d += 1;
    }
    if d > 0 && d < bytes.len() {
        let rest = &t[d..];
        if let Some(after) = rest
            .strip_prefix('.')
            .or_else(|| rest.strip_prefix(')'))
            .or_else(|| rest.strip_prefix(':'))
        {
            let trimmed = after.trim_start();
            if !trimmed.is_empty() {
                return trimmed;
            }
        } else if let Some(after_sp) = rest.strip_prefix(' ') {
            let trimmed = after_sp.trim_start();
            if let Some(first_ch) = trimmed.chars().next() {
                if first_ch.is_alphabetic() || first_ch == '\'' || first_ch == '"' {
                    return trimmed;
                }
            }
        }
    }
    t
}

pub fn clean_hymn_body(raw: &str) -> String {
    let mut cleaned_stanzas: Vec<String> = Vec::new();
    for stanza in raw.replace("\r\n", "\n").split("\n\n") {
        let lines: Vec<String> = stanza
            .lines()
            .map(|l| l.trim())
            .filter(|l| !l.is_empty() && !is_standalone_verse_marker(l))
            .map(|l| strip_leading_verse_number(l).to_string())
            .filter(|l| !l.is_empty())
            .collect();
        if !lines.is_empty() {
            cleaned_stanzas.push(lines.join("\n"));
        }
    }
    cleaned_stanzas.join("\n\n")
}

/// Builds clean presentation slides:
/// - For HYMN (songs): Slide 1 is ALWAYS a dedicated Title Slide; Slide 2+ are lyrics-only stanzas.
/// - For SCRIPTURE: Keeps multiple selected verses together on one slide unless exceeding safe readable capacity.
pub fn paginate_slide(
    title: &str,
    subtitle: &str,
    body: &str,
    source_kind: &str,
    scale_percent: u32,
) -> Vec<String> {
    let kind = source_kind.trim().to_uppercase();
    let clamped = scale_percent.clamp(70, 160);

    if kind == "SERMON_SLIDE" {
        let cleaned = body.replace("\r\n", "\n");
        let trimmed = cleaned.trim();
        if trimmed.is_empty() {
            return vec![title.trim().to_string()];
        }
        return vec![trimmed.to_string()];
    }

    if kind == "HYMN" || kind == "SERMON" {
        let mut pages = Vec::new();
        let clean_title = title.trim();
        let clean_sub = subtitle.trim();
        if !clean_sub.is_empty() {
            pages.push(format!("{}\n{}", clean_title, clean_sub));
        } else {
            pages.push(clean_title.to_string());
        }
        let max_chars: usize =
            ((240.0 * (100.0 / clamped as f64)).round() as usize).clamp(110, 340);
        let cleaned = if kind == "HYMN" {
            clean_hymn_body(body)
        } else {
            body.replace("\r\n", "\n")
        };
        let trimmed = cleaned.trim();
        if !trimmed.is_empty() {
            for stanza in trimmed.split("\n\n") {
                let st = stanza.trim();
                if st.is_empty() {
                    continue;
                }
                let lines: Vec<&str> = st
                    .lines()
                    .map(|l| l.trim())
                    .filter(|l| !l.is_empty())
                    .collect();
                if st.len() <= max_chars && lines.len() <= 5 {
                    pages.push(lines.join("\n"));
                } else {
                    let mut cur = String::new();
                    let mut cur_lines = 0usize;
                    for ln in lines {
                        if !cur.is_empty()
                            && (cur.len() + 1 + ln.len() > max_chars || cur_lines >= 4)
                        {
                            pages.push(cur);
                            cur = ln.to_string();
                            cur_lines = 1;
                        } else {
                            if !cur.is_empty() {
                                cur.push('\n');
                            }
                            cur.push_str(ln);
                            cur_lines += 1;
                        }
                    }
                    if !cur.is_empty() {
                        pages.push(cur);
                    }
                }
            }
        }
        return pages;
    }

    // SCRIPTURE or general: preserve multiple selected verses together on the same slide
    // and only split at verse/line boundaries if genuinely exceeding safe readable capacity.
    let max_chars: usize = ((580.0 * (100.0 / clamped as f64)).round() as usize).clamp(380, 720);
    let trimmed = body.trim();
    if trimmed.is_empty() {
        return vec![String::new()];
    }
    if trimmed.len() <= max_chars {
        return vec![trimmed.to_string()];
    }
    let mut pages = Vec::new();
    let mut current = String::new();
    for block in trimmed.split('\n') {
        let b = block.trim();
        if b.is_empty() {
            continue;
        }
        if !current.is_empty() && current.len() + 1 + b.len() > max_chars {
            pages.push(current);
            current = String::new();
        }
        if b.len() <= max_chars {
            if !current.is_empty() {
                current.push('\n');
            }
            current.push_str(b);
        } else {
            for word in b.split_whitespace() {
                let cand = if current.is_empty() {
                    word.len()
                } else {
                    current.len() + 1 + word.len()
                };
                if cand > max_chars && !current.is_empty() {
                    pages.push(current);
                    current = word.to_string();
                } else {
                    if !current.is_empty() {
                        current.push(' ');
                    }
                    current.push_str(word);
                }
            }
        }
    }
    if !current.is_empty() {
        pages.push(current);
    }
    if pages.is_empty() {
        pages.push(trimmed.to_string());
    }
    pages
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn verifies_complete_66_book_offline_bibles_and_hymns() {
        let verses = builtin_verses();
        assert!(
            verses.len() > 90_000,
            "Expected >90k verses, got {}",
            verses.len()
        );
        let ps119 = search_verses(&verses, "Psalms 119", "KJV");
        assert_eq!(ps119.len(), 176, "Psalm 119 must return all 176 verses");
        let hymns = builtin_hymns();
        assert!(
            hymns.len() >= 400,
            "Expected >=400 offline hymns, got {}",
            hymns.len()
        );
    }

    #[test]
    fn song_slide_1_is_title_only_and_slide_2_is_lyrics() {
        let pages = paginate_slide("Amazing Grace", "John Newton", "Amazing grace how sweet the sound\nThat saved a wretch like me\n\nTwas grace that taught my heart to fear", "HYMN", 100);
        assert_eq!(pages.len(), 3);
        assert_eq!(pages[0], "Amazing Grace\nJohn Newton");
        assert!(!pages[1].contains("Amazing Grace\nJohn Newton"));
    }

    #[test]
    fn multi_verse_scripture_stays_together_on_one_slide() {
        let body = "16 For God so loved the world, that he gave his only begotten Son.\n17 For God sent not his Son into the world to condemn the world.";
        let pages = paginate_slide("John 3:16–17", "KJV", body, "SCRIPTURE", 100);
        assert_eq!(
            pages.len(),
            1,
            "Two short verses must display together on one slide"
        );
        assert!(pages[0].contains("16 For God") && pages[0].contains("17 For God"));
    }

    #[test]
    fn hymn_strips_standalone_verse_numbers() {
        let body = "1\n\nJesus, Jesus, how I trust Him!\nHow I've proved Him o'er and o'er\n\n2\n\nO how sweet to trust in Jesus";
        let pages = paginate_slide("'Tis So Sweet", "Classic Hymnal", body, "HYMN", 160);
        assert_eq!(pages.len(), 3);
        assert_eq!(pages[0], "'Tis So Sweet\nClassic Hymnal");
        assert!(pages[1].starts_with("Jesus, Jesus"));
        assert!(!pages.iter().any(|p| p.trim() == "1" || p.trim() == "2"));
    }
}
