//! Biblioteca de apps al estilo de la App Library del iPhone: carpetas automáticas
//! por categoría, más "Sugerencias" (uso reciente) y "Añadidas recientemente".

use crate::search::normalize;
use crate::usage;

// --- Categorías (los nombres visibles se traducen en Kotlin) ---
pub const CAT_OTHER: i32 = 0;
pub const CAT_SOCIAL: i32 = 1;
pub const CAT_GAMES: i32 = 2;
pub const CAT_MUSIC: i32 = 3;
pub const CAT_VIDEO: i32 = 4;
pub const CAT_PHOTOS: i32 = 5;
pub const CAT_TRAVEL: i32 = 6;
pub const CAT_PRODUCTIVITY: i32 = 7;
pub const CAT_FINANCE: i32 = 8;
pub const CAT_SHOPPING: i32 = 9;
pub const CAT_NEWS: i32 = 10;
pub const CAT_HEALTH: i32 = 11;
pub const CAT_EDUCATION: i32 = 12;
pub const CAT_UTILITIES: i32 = 13;
/// Carpetas especiales.
pub const FOLDER_SUGGESTED: i32 = 100;
pub const FOLDER_RECENT: i32 = 101;

/// Bit de `flags`: app del sistema.
pub const FLAG_SYSTEM: i32 = 1;

/// Fragmentos de nombre de paquete por categoría. El ORDEN importa: la primera
/// coincidencia gana (p. ej. "musically" = TikTok va en Social antes que Música,
/// y "ubereats" en Compras antes que "uber" en Viajes).
const PACKAGE_RULES: &[(i32, &[&str])] = &[
    (CAT_SOCIAL, &[
        "whatsapp", "telegram", "instagram", "facebook", "twitter", "musically", "ss.android.ugc",
        "snapchat", "discord", "thoughtcrime.securesms", "linkedin", "reddit", "pinterest", "tinder",
        "bumble", "viber", "jp.naver.line", "tencent.mm", "mastodon", "bluesky", "messaging", ".mms",
        "dialer", "contacts", "messenger",
    ]),
    (CAT_MUSIC, &[
        "spotify", "deezer", "soundcloud", "music", "audible", "podcast", "shazam", "tidal",
        "amazon.mp3", "pandora", "tunein", "anghami", "miui.player", "radio",
    ]),
    (CAT_PHOTOS, &[
        "camera", "gallery", "photos", "lightroom", "snapseed", "picsart", "canva", "vsco", "capcut",
        "inshot", "screenrecorder", "psmobile", "ar.lens",
    ]),
    (CAT_SHOPPING, &[
        "amazon.mshop", "mercadolibre", "shein", "temu", "aliexpress", "shop", "walmart", "coppel",
        "liverpool", "costco", "ebay", "etsy", "rappi", "ubereats", "ubercab.eats", "food", "doordash", "glovo",
        "justeat", "dominos", "mcdonalds", "starbucks", "oxxo", "pedidosya", "ifood", "cornershop",
    ]),
    (CAT_FINANCE, &[
        "bank", "banco", "bbva", "santander", "banorte", "banamex", "com.citi", "hsbc", "scotiabank",
        "nu.production", "nubank", "mercadopago", "paypal", "revolut", "transferwise", "binance",
        "coinbase", "bitso", "storicard", "klar", "wallet", "squareup.cash", "venmo", "invest", "trading",
        "bancomer", "inbursa", "bancoazteca",
    ]),
    (CAT_GAMES, &[
        "game", "supercell", "com.king.", "roblox", "mojang", "minecraft", "activision", "garena",
        "mihoyo", "hoyoverse", "epicgames", "gameloft", "rovio", "playrix", "zynga", "ubisoft", "pubg",
        "tencent.ig", "freefire", "nintendo", "squareenix", "netmarble", "com.chess", "lichess",
        "nianticlabs",
    ]),
    (CAT_VIDEO, &[
        "youtube", "netflix", "amazon.avod", "disney", "com.hbo", "com.wbd", "twitch", "vlc", "mxtech",
        "crunchyroll", "pluto", "televisa.vix", "paramount", "video", "kick.mobile",
    ]),
    (CAT_TRAVEL, &[
        "maps", "waze", "uber", "didi", "cabify", "moovit", "transit", "citymapper", "airbnb", "booking",
        "expedia", "tripadvisor", "skyscanner", "aeromexico", "volaris", "vivaaerobus", "latam",
        "avianca", "iberia", "ryanair", "renfe", "blablacar", "indriver",
    ]),
    (CAT_PRODUCTIVITY, &[
        "android.gm", "gmail", "outlook", "office", "docs", "sheets", "slides", "drive", "dropbox",
        "onedrive", "notion", "obsidian", "evernote", "todoist", "trello", "slack", "teams", "zoom",
        "meetings", "calendar", "keep", "notes", "chatgpt", "anthropic", "bard", "gemini", "perplexity",
        "copilot", "deepseek", "translate", "wps", "github", "jira", "asana", "com.monday", "realtimeboard",
        "figma", "clickup", "mail", "adobe.reader",
    ]),
    (CAT_NEWS, &[
        "news", "noticias", "kindle", "wattpad", "com.medium", "flipboard", "nytimes", "elpais", "bbc",
        "cnn", "apps.books", "webtoon", "manga", "comic",
    ]),
    (CAT_HEALTH, &[
        "fitness", "fitbit", "hm.health", "zepp", "strava", "health", "salud", "com.nike", "adidas",
        "runtastic", "myfitnesspal", "com.calm", "headspace", "sleep", "periodtracker", "workout", "yoga",
    ]),
    (CAT_EDUCATION, &[
        "duolingo", "classroom", "education", "coursera", "udemy", "platzi", "khanacademy", "babbel",
        "busuu", "quizlet", "photomath", "brainly", "instructure", "moodle", "ankidroid",
    ]),
    (CAT_UTILITIES, &[
        "settings", "calculator", "clock", "filemanager", "fileexplorer", "files", "compass", "recorder",
        "securitycenter", "cleaner", "weather", "flashlight", "torch", "scanner", "authenticator", "vpn",
        "chrome", "firefox", "brave", "opera", "browser", "duckduckgo", "emmx", "theme", "wallpaper",
        "backup", "smarthome", "inputmethod", "assistant", "googlequicksearchbox", "vending", "mipicks",
        "downloads", "android.stk",
    ]),
];

/// Palabras del nombre visible (normalizado) por categoría.
const LABEL_RULES: &[(i32, &[&str])] = &[
    (CAT_SOCIAL, &["mensajes", "messages", "telefono", "phone", "contactos", "contacts"]),
    (CAT_FINANCE, &["banco", "bank", "finanzas", "wallet", "cartera"]),
    (CAT_PHOTOS, &["camara", "camera", "galeria", "gallery", "fotos", "photos"]),
    (CAT_MUSIC, &["musica", "music", "radio", "podcast", "podcasts"]),
    (CAT_VIDEO, &["video", "videos", "tv", "peliculas"]),
    (CAT_TRAVEL, &["mapas", "maps", "viajes", "travel"]),
    (CAT_GAMES, &["juego", "juegos", "game", "games"]),
    (CAT_NEWS, &["noticias", "news", "libros", "books"]),
    (CAT_HEALTH, &["salud", "health", "fitness"]),
    (CAT_PRODUCTIVITY, &["correo", "mail", "calendario", "calendar", "notas", "notes", "documentos"]),
    (CAT_UTILITIES, &[
        "calculadora", "reloj", "clock", "ajustes", "configuracion", "settings", "archivos", "files",
        "clima", "tiempo", "linterna", "brujula", "grabadora", "seguridad", "descargas", "escaner",
        "temas", "navegador", "browser",
    ]),
];

/// Categoría de Android (`ApplicationInfo.category`) → categoría propia.
fn from_android_category(c: i32) -> Option<i32> {
    match c {
        0 => Some(CAT_GAMES),
        1 => Some(CAT_MUSIC),
        2 => Some(CAT_VIDEO),
        3 => Some(CAT_PHOTOS),
        4 => Some(CAT_SOCIAL),
        5 => Some(CAT_NEWS),
        6 => Some(CAT_TRAVEL),
        7 => Some(CAT_PRODUCTIVITY),
        8 => Some(CAT_UTILITIES),
        _ => None,
    }
}

/// Clasifica una app. Prioridad: paquete conocido → palabras del nombre →
/// categoría declarada por la app → app del sistema (Utilidades) → Otras.
pub fn classify(package: &str, label: &str, android_category: i32, flags: i32) -> i32 {
    let pkg = package.to_lowercase();
    for (cat, frags) in PACKAGE_RULES {
        if frags.iter().any(|f| pkg.contains(f)) {
            return *cat;
        }
    }
    let norm = normalize(label);
    let words: Vec<&str> = norm.split(' ').collect();
    for (cat, keys) in LABEL_RULES {
        if keys.iter().any(|k| words.contains(k)) {
            return *cat;
        }
    }
    if let Some(c) = from_android_category(android_category) {
        return c;
    }
    if flags & FLAG_SYSTEM != 0 {
        return CAT_UTILITIES;
    }
    CAT_OTHER
}

/// Datos de cada app necesarios para montar la biblioteca.
#[derive(Clone, Copy, Debug)]
pub struct AppMeta {
    pub category: i32,
    pub usage_score: f32,
    pub usage_last_ms: i64,
    pub install_ms: i64,
    /// Posición en el orden alfabético (desempate estable).
    pub alpha: usize,
}

pub struct Params {
    pub now_ms: i64,
    pub half_life_ms: i64,
    pub suggested_max: usize,
    pub recent_max: usize,
    pub recent_window_ms: i64,
}

impl Default for Params {
    fn default() -> Self {
        Params {
            now_ms: 0,
            half_life_ms: 7 * 86_400_000,
            suggested_max: 4,
            recent_max: 8,
            recent_window_ms: 14 * 86_400_000,
        }
    }
}

/// Las secciones creadas por el usuario tienen ids a partir de aquí.
pub const CUSTOM_BASE: i32 = 1000;

/// Sección creada por el usuario: sus apps en el orden elegido por él.
#[derive(Clone, Debug, PartialEq)]
pub struct Custom {
    pub id: i32,
    pub apps: Vec<usize>,
}

/// Carpetas automáticas en orden por defecto: (id, índices de apps ordenados).
pub fn build(apps: &[AppMeta], p: &Params) -> Vec<(i32, Vec<usize>)> {
    compose(apps, &[], &[], p)
}

/// Biblioteca completa.
///
/// * Las apps que están en alguna sección propia (`custom`) salen de su categoría
///   automática (cada app vive en una sola sección); Sugerencias y Recientes siguen
///   mostrándolo todo.
/// * Las secciones propias se muestran aunque estén vacías, para poder llenarlas.
/// * `order`: orden elegido por el usuario (ids). Las secciones que no aparezcan
///   (p. ej. una categoría nueva) van detrás, en el orden por defecto.
///   Vacío = orden automático: especiales, propias, categorías por uso, "Otras" al final.
pub fn compose(apps: &[AppMeta], custom: &[Custom], order: &[i32], p: &Params) -> Vec<(i32, Vec<usize>)> {
    let score: Vec<f32> = apps
        .iter()
        .map(|a| usage::decayed(a.usage_score, a.usage_last_ms, p.now_ms, p.half_life_ms))
        .collect();
    let by_usage = |a: &usize, b: &usize| {
        score[*b]
            .partial_cmp(&score[*a])
            .unwrap_or(std::cmp::Ordering::Equal)
            .then(apps[*a].alpha.cmp(&apps[*b].alpha))
    };
    let mut in_custom = vec![false; apps.len()];
    for c in custom {
        for &i in &c.apps {
            if let Some(flag) = in_custom.get_mut(i) {
                *flag = true;
            }
        }
    }
    let mut default = Vec::new();

    // Sugerencias: lo más usado últimamente.
    let mut used: Vec<usize> = (0..apps.len()).filter(|&i| score[i] > 0.01).collect();
    used.sort_by(by_usage);
    used.truncate(p.suggested_max);
    if !used.is_empty() {
        default.push((FOLDER_SUGGESTED, used));
    }

    // Añadidas recientemente: instaladas dentro de la ventana, la más nueva primero.
    let since = p.now_ms - p.recent_window_ms;
    let mut recent: Vec<usize> = (0..apps.len())
        .filter(|&i| apps[i].install_ms > since && apps[i].install_ms <= p.now_ms)
        .collect();
    recent.sort_by(|a, b| apps[*b].install_ms.cmp(&apps[*a].install_ms).then(apps[*a].alpha.cmp(&apps[*b].alpha)));
    recent.truncate(p.recent_max);
    if !recent.is_empty() {
        default.push((FOLDER_RECENT, recent));
    }

    // Secciones propias, en orden de creación (con sus apps válidas y sin repetir).
    for c in custom {
        let mut seen = std::collections::HashSet::new();
        let list: Vec<usize> = c.apps.iter().copied().filter(|&i| i < apps.len() && seen.insert(i)).collect();
        default.push((c.id, list));
    }

    // Categorías automáticas con las apps que no están en secciones propias.
    let mut groups: Vec<(i32, Vec<usize>, f32)> = Vec::new();
    for (i, a) in apps.iter().enumerate() {
        if in_custom[i] {
            continue;
        }
        match groups.iter_mut().find(|g| g.0 == a.category) {
            Some(g) => {
                g.1.push(i);
                g.2 += score[i];
            }
            None => groups.push((a.category, vec![i], score[i])),
        }
    }
    for g in groups.iter_mut() {
        g.1.sort_by(by_usage);
    }
    groups.sort_by(|a, b| {
        (a.0 == CAT_OTHER)
            .cmp(&(b.0 == CAT_OTHER))
            .then(b.2.partial_cmp(&a.2).unwrap_or(std::cmp::Ordering::Equal))
            .then(b.1.len().cmp(&a.1.len()))
            .then(a.0.cmp(&b.0))
    });
    default.extend(groups.into_iter().map(|(id, v, _)| (id, v)));

    if order.is_empty() {
        return default;
    }
    let mut slots: Vec<Option<(i32, Vec<usize>)>> = default.into_iter().map(Some).collect();
    let mut out = Vec::with_capacity(slots.len());
    for id in order {
        if let Some(slot) = slots.iter_mut().find(|s| s.as_ref().is_some_and(|f| f.0 == *id)) {
            out.push(slot.take().unwrap());
        }
    }
    out.extend(slots.into_iter().flatten());
    out
}

/// Lee secciones propias aplanadas `[id, n, i1..in, ...]` (formato de JNI).
pub fn unflatten_custom(flat: &[i32]) -> Vec<Custom> {
    let mut out = Vec::new();
    let mut i = 0;
    while i + 1 < flat.len() {
        let id = flat[i];
        let n = flat[i + 1].max(0) as usize;
        let end = (i + 2 + n).min(flat.len());
        let apps = flat[i + 2..end].iter().filter(|&&x| x >= 0).map(|&x| x as usize).collect();
        out.push(Custom { id, apps });
        i = end;
    }
    out
}

/// Aplana las carpetas para JNI: `[id, n, i1..in, id, n, ...]`.
pub fn flatten(folders: &[(i32, Vec<usize>)]) -> Vec<i32> {
    let mut v = Vec::new();
    for (id, apps) in folders {
        v.push(*id);
        v.push(apps.len() as i32);
        v.extend(apps.iter().map(|&i| i as i32));
    }
    v
}

#[cfg(test)]
mod tests {
    use super::*;
    const DAY: i64 = 86_400_000;

    #[test]
    fn clasifica_por_paquete() {
        assert_eq!(classify("com.whatsapp", "WhatsApp", -1, 0), CAT_SOCIAL);
        assert_eq!(classify("com.zhiliaoapp.musically", "TikTok", -1, 0), CAT_SOCIAL);
        assert_eq!(classify("com.google.android.apps.youtube.music", "YT Music", -1, 0), CAT_MUSIC);
        assert_eq!(classify("com.google.android.youtube", "YouTube", -1, 0), CAT_VIDEO);
        assert_eq!(classify("com.ubercab.eats", "Uber Eats", -1, 0), CAT_SHOPPING);
        assert_eq!(classify("com.ubercab", "Uber", -1, 0), CAT_TRAVEL);
        assert_eq!(classify("com.google.android.gm", "Gmail", -1, 0), CAT_PRODUCTIVITY);
        assert_eq!(classify("com.google.android.apps.maps", "Maps", -1, 0), CAT_TRAVEL);
        assert_eq!(classify("com.mercadopago.wallet", "Mercado Pago", -1, 0), CAT_FINANCE);
        assert_eq!(classify("com.supercell.clashroyale", "Clash Royale", -1, 0), CAT_GAMES);
        assert_eq!(classify("com.miui.calculator", "Calculadora", -1, FLAG_SYSTEM), CAT_UTILITIES);
        assert_eq!(classify("com.android.chrome", "Chrome", -1, 0), CAT_UTILITIES);
        assert_eq!(classify("com.anthropic.claude", "Claude", -1, 0), CAT_PRODUCTIVITY);
        // Fragmentos cortos que no deben colarse dentro de otras palabras.
        assert_eq!(classify("com.google.android.googlequicksearchbox", "Google", -1, FLAG_SYSTEM), CAT_UTILITIES);
        assert_eq!(classify("com.hbo.hbonow", "Max", -1, 0), CAT_VIDEO);
        assert_eq!(classify("com.example.mirrorcast", "Mirror", -1, 0), CAT_OTHER);
    }

    #[test]
    fn clasifica_por_nombre_categoria_y_sistema() {
        assert_eq!(classify("mx.algo.app", "Banco Ejemplo", -1, 0), CAT_FINANCE);
        assert_eq!(classify("com.xyz.cam", "Cámara Pro", -1, 0), CAT_PHOTOS);
        assert_eq!(classify("com.xyz.abc", "Algo", 0, 0), CAT_GAMES); // categoría Android GAME
        assert_eq!(classify("com.vendor.tool", "Herramienta", -1, FLAG_SYSTEM), CAT_UTILITIES);
        assert_eq!(classify("com.vendor.tool", "Herramienta", -1, 0), CAT_OTHER);
    }

    fn meta(cat: i32, score: f32, install: i64, alpha: usize) -> AppMeta {
        AppMeta { category: cat, usage_score: score, usage_last_ms: 100 * DAY, install_ms: install, alpha }
    }

    #[test]
    fn carpetas_y_orden() {
        let now = 100 * DAY;
        let apps = vec![
            meta(CAT_SOCIAL, 5.0, 0, 0),        // 0
            meta(CAT_SOCIAL, 1.0, 0, 1),        // 1
            meta(CAT_OTHER, 9.0, 0, 2),         // 2 muy usada pero "Otras"
            meta(CAT_GAMES, 0.0, now - DAY, 3), // 3 recién instalada
            meta(CAT_UTILITIES, 0.0, 0, 4),     // 4
        ];
        let p = Params { now_ms: now, ..Params::default() };
        let f = build(&apps, &p);
        let ids: Vec<i32> = f.iter().map(|x| x.0).collect();
        assert_eq!(ids, vec![FOLDER_SUGGESTED, FOLDER_RECENT, CAT_SOCIAL, CAT_GAMES, CAT_UTILITIES, CAT_OTHER]);
        assert_eq!(f[0].1, vec![2, 0, 1]); // sugerencias por uso
        assert_eq!(f[1].1, vec![3]);
        assert_eq!(f[2].1, vec![0, 1]); // dentro de la carpeta, por uso
    }

    #[test]
    fn sin_uso_ni_recientes_no_hay_carpetas_especiales() {
        let apps = vec![meta(CAT_SOCIAL, 0.0, 0, 0)];
        let f = build(&apps, &Params { now_ms: 100 * DAY, ..Params::default() });
        assert_eq!(f.len(), 1);
        assert_eq!(f[0].0, CAT_SOCIAL);
        assert!(build(&[], &Params::default()).is_empty());
    }

    #[test]
    fn secciones_propias_sacan_apps_de_su_categoria() {
        let now = 100 * DAY;
        let apps = vec![
            meta(CAT_SOCIAL, 0.0, 0, 0),    // 0
            meta(CAT_SOCIAL, 0.0, 0, 1),    // 1 -> sección propia
            meta(CAT_GAMES, 0.0, 0, 2),     // 2 -> sección propia
            meta(CAT_UTILITIES, 0.0, 0, 3), // 3
        ];
        let custom = vec![Custom { id: CUSTOM_BASE + 1, apps: vec![2, 1] }, Custom { id: CUSTOM_BASE + 2, apps: vec![] }];
        let p = Params { now_ms: now, ..Params::default() };
        let f = compose(&apps, &custom, &[], &p);
        let ids: Vec<i32> = f.iter().map(|x| x.0).collect();
        // Propias antes que las automáticas; la vacía también aparece; Juegos desaparece (vacía).
        assert_eq!(ids, vec![CUSTOM_BASE + 1, CUSTOM_BASE + 2, CAT_SOCIAL, CAT_UTILITIES]);
        assert_eq!(f[0].1, vec![2, 1]); // orden elegido por el usuario
        assert_eq!(f[2].1, vec![0]); // la app 1 ya no está en Social
    }

    #[test]
    fn orden_del_usuario_y_secciones_nuevas_detras() {
        let apps = vec![meta(CAT_SOCIAL, 0.0, 0, 0), meta(CAT_GAMES, 0.0, 0, 1), meta(CAT_MUSIC, 0.0, 0, 2)];
        let custom = vec![Custom { id: CUSTOM_BASE + 7, apps: vec![] }];
        let p = Params { now_ms: 100 * DAY, ..Params::default() };
        // El usuario ordenó: Música, su sección; Social y Juegos no están en la lista. 999 ya no existe.
        let f = compose(&apps, &custom, &[CAT_MUSIC, 999, CUSTOM_BASE + 7], &p);
        let ids: Vec<i32> = f.iter().map(|x| x.0).collect();
        assert_eq!(ids[..2], [CAT_MUSIC, CUSTOM_BASE + 7]);
        assert_eq!(ids.len(), 4);
        assert!(ids.contains(&CAT_SOCIAL) && ids.contains(&CAT_GAMES));
    }

    #[test]
    fn indices_invalidos_y_repetidos_se_ignoran() {
        let apps = vec![meta(CAT_SOCIAL, 0.0, 0, 0)];
        let custom = vec![Custom { id: CUSTOM_BASE, apps: vec![0, 0, 5] }];
        let f = compose(&apps, &custom, &[], &Params { now_ms: 100 * DAY, ..Params::default() });
        assert_eq!(f, vec![(CUSTOM_BASE, vec![0])]);
    }

    #[test]
    fn lectura_de_secciones_aplanadas() {
        assert_eq!(
            unflatten_custom(&[1001, 2, 4, 5, 1002, 0, 1003, 3, 7]),
            vec![
                Custom { id: 1001, apps: vec![4, 5] },
                Custom { id: 1002, apps: vec![] },
                Custom { id: 1003, apps: vec![7] }, // truncado: no falla
            ]
        );
    }

    #[test]
    fn aplanado() {
        assert_eq!(flatten(&[(1, vec![4, 5]), (100, vec![])]), vec![1, 2, 4, 5, 100, 0]);
    }
}
