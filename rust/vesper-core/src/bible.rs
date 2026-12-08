use serde::{Deserialize, Serialize};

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

pub fn builtin_verses() -> Vec<ScriptureVerse> {
    let raw = [
        ("kjv-gen-1-1", "KJV", "Genesis 1:1", "Genesis", 1, "1", "In the beginning God created the heaven and the earth."),
        ("kjv-psa-23-1-3", "KJV", "Psalm 23:1-3", "Psalms", 23, "1-3", "The LORD is my shepherd; I shall not want. He maketh me to lie down in green pastures: he leadeth me beside the still waters. He restoreth my soul: he leadeth me in the paths of righteousness for his name's sake."),
        ("kjv-psa-46-1", "KJV", "Psalm 46:1", "Psalms", 46, "1", "God is our refuge and strength, a very present help in trouble."),
        ("kjv-psa-46-10", "KJV", "Psalm 46:10", "Psalms", 46, "10", "Be still, and know that I am God: I will be exalted among the heathen, I will be exalted in the earth."),
        ("kjv-psa-95-1-2", "KJV", "Psalm 95:1-2", "Psalms", 95, "1-2", "O come, let us sing unto the LORD: let us make a joyful noise to the rock of our salvation. Let us come before his presence with thanksgiving, and make a joyful noise unto him with psalms."),
        ("kjv-psa-100-4", "KJV", "Psalm 100:4", "Psalms", 100, "4", "Enter into his gates with thanksgiving, and into his courts with praise: be thankful unto him, and bless his name."),
        ("kjv-psa-119-105", "KJV", "Psalm 119:105", "Psalms", 119, "105", "Thy word is a lamp unto my feet, and a light unto my path."),
        ("kjv-pro-3-5-6", "KJV", "Proverbs 3:5-6", "Proverbs", 3, "5-6", "Trust in the LORD with all thine heart; and lean not unto thine own understanding. In all thy ways acknowledge him, and he shall direct thy paths."),
        ("kjv-isa-40-31", "KJV", "Isaiah 40:31", "Isaiah", 40, "31", "But they that wait upon the LORD shall renew their strength; they shall mount up with wings as eagles; they shall run, and not be weary; and they shall walk, and not faint."),
        ("kjv-isa-41-10", "KJV", "Isaiah 41:10", "Isaiah", 41, "10", "Fear thou not; for I am with thee: be not dismayed; for I am thy God: I will strengthen thee; yea, I will help thee; yea, I will uphold thee with the right hand of my righteousness."),
        ("kjv-mat-11-28", "KJV", "Matthew 11:28", "Matthew", 11, "28", "Come unto me, all ye that labour and are heavy laden, and I will give you rest."),
        ("kjv-mat-28-19-20", "KJV", "Matthew 28:19-20", "Matthew", 28, "19-20", "Go ye therefore, and teach all nations, baptizing them in the name of the Father, and of the Son, and of the Holy Ghost: Teaching them to observe all things whatsoever I have commanded you: and, lo, I am with you alway, even unto the end of the world. Amen."),
        ("kjv-jhn-3-16", "KJV", "John 3:16", "John", 3, "16", "For God so loved the world, that he gave his only begotten Son, that whosoever believeth in him should not perish, but have everlasting life."),
        ("kjv-jhn-14-6", "KJV", "John 14:6", "John", 14, "6", "Jesus saith unto him, I am the way, the truth, and the life: no man cometh unto the Father, but by me."),
        ("kjv-rom-8-28", "KJV", "Romans 8:28", "Romans", 8, "28", "And we know that all things work together for good to them that love God, to them who are the called according to his purpose."),
        ("kjv-php-4-6-7", "KJV", "Philippians 4:6-7", "Philippians", 4, "6-7", "Be careful for nothing; but in every thing by prayer and supplication with thanksgiving let your requests be made known unto God. And the peace of God, which passeth all understanding, shall keep your hearts and minds through Christ Jesus."),
        ("kjv-php-4-13", "KJV", "Philippians 4:13", "Philippians", 4, "13", "I can do all things through Christ which strengtheneth me."),
        ("kjv-heb-11-1", "KJV", "Hebrews 11:1", "Hebrews", 11, "1", "Now faith is the substance of things hoped for, the evidence of things not seen."),
        ("kjv-rev-21-4", "KJV", "Revelation 21:4", "Revelation", 21, "4", "And God shall wipe away all tears from their eyes; and there shall be no more death, neither sorrow, nor crying, neither shall there be any more pain: for the former things are passed away."),
        ("tag-psa-23-1", "TAG", "Awit 23:1", "Awit", 23, "1", "Ang Panginoon ay aking pastor; hindi ako magkukulang."),
        ("tag-psa-46-1", "TAG", "Awit 46:1", "Awit", 46, "1", "Ang Dios ay ating kanlungan at kalakasan, handang saklolo sa kabagabagan."),
        ("tag-psa-119-105", "TAG", "Awit 119:105", "Awit", 119, "105", "Ang salita mo'y ilawan sa aking mga paa, at liwanag sa aking landas."),
        ("tag-pro-3-5-6", "TAG", "Kawikaan 3:5-6", "Kawikaan", 3, "5-6", "Tumiwala ka sa Panginoon ng buong puso mo, at huwag kang manalig sa iyong sariling kaunawaan: Kilalanin mo siya sa lahat ng iyong mga lakad, at kaniyang ituturo ang iyong mga landas."),
        ("tag-jhn-3-16", "TAG", "Juan 3:16", "Juan", 3, "16", "Sapagka't gayon na lamang ang pagsinta ng Dios sa sanglibutan, na ibinigay niya ang kaniyang bugtong na Anak, upang ang sinomang sa kaniya'y sumampalataya ay huwag mapahamak, kundi magkaroon ng buhay na walang hanggan."),
        ("tag-php-4-13", "TAG", "Filipos 4:13", "Filipos", 4, "13", "Lahat ng mga bagay ay aking magagawa doon sa nagpapalakas sa akin."),
        ("hil-psa-23-1", "HIL", "Salmo 23:1", "Salmo", 23, "1", "Ang Ginoo amo ang akon manugbantay; wala na ako sing kulang pa."),
        ("hil-psa-46-1", "HIL", "Salmo 46:1", "Salmo", 46, "1", "Ang Dios amo ang aton dalangpan kag kusog, kag handa pirme sa pagbulig sa tion sang kalisod."),
        ("hil-psa-119-105", "HIL", "Salmo 119:105", "Salmo", 119, "105", "Ang imo pulong pareho sang suga nga nagaiwag sa akon alagyan."),
        ("hil-jhn-3-16", "HIL", "Juan 3:16", "Juan", 3, "16", "Kay ginahigugma gid sang Dios ang kalibutan, amo gani nga ginhatag niya ang iya bugtong nga Anak, agod nga ang bisan sin-o nga magtuo sa iya indi mawala kundi makaangkon sang kabuhi nga wala sing katapusan."),
        ("hil-php-4-13", "HIL", "Filipos 4:13", "Filipos", 4, "13", "Mahimo ko ang tanan nga butang paagi kay Cristo nga nagapabakod sa akon."),
    ];
    raw.into_iter()
        .map(|(id, tr, rf, bk, ch, vs, txt)| ScriptureVerse {
            id: id.to_string(),
            translation: tr.to_string(),
            reference: rf.to_string(),
            book: bk.to_string(),
            chapter: ch,
            verse: vs.to_string(),
            text: txt.to_string(),
        })
        .collect()
}

pub fn search_verses(verses: &[ScriptureVerse], query: &str, translation: &str) -> Vec<ScriptureVerse> {
    let q = query.trim().to_lowercase();
    let tr = translation.trim().to_uppercase();
    let filter_tr = !tr.is_empty() && tr != "ALL";

    verses
        .iter()
        .filter(|v| {
            if filter_tr && v.translation.to_uppercase() != tr {
                return false;
            }
            if q.is_empty() {
                return true;
            }
            v.reference.to_lowercase().contains(&q)
                || v.book.to_lowercase().contains(&q)
                || v.text.to_lowercase().contains(&q)
        })
        .take(80)
        .cloned()
        .collect()
}

/// Deterministic lossless word-boundary pagination for 70%-160% projector scaling.
pub fn paginate_text(text: &str, scale_percent: u32) -> Vec<String> {
    let clamped = scale_percent.clamp(70, 160);
    // Larger font scale -> fewer characters per slide so text never clips.
    let max_chars: usize = ((220.0 * (100.0 / clamped as f64)).round() as usize).clamp(80, 320);

    let trimmed = text.trim();
    if trimmed.is_empty() {
        return vec![String::new()];
    }

    let mut pages = Vec::new();
    for para in trimmed.split("

") {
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
