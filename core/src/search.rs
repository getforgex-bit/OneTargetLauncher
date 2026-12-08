//! Índice de apps: orden alfabético en español, secciones A–Z (con Ñ) y búsqueda.
//!
//! La búsqueda ignora mayúsculas y acentos ("camara" encuentra "Cámara") y entiende
//! prefijos de palabra ("maps" → "Google Maps"), iniciales ("gm" → "Google Maps")
//! y abreviaturas tipo subsecuencia ("wsp" → "WhatsApp").

use std::cmp::Ordering;
use unicode_normalization::char::is_combining_mark;
use unicode_normalization::UnicodeNormalization;

/// Sección para todo lo que no empieza por una letra latina.
pub const SECTION_OTHER: char = '#';

/// Minúsculas, sin acentos (salvo la ñ) y con la puntuación convertida en espacios.
pub fn normalize(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    for ch in s.chars().flat_map(char::to_lowercase) {
        if ch == 'ñ' {
            out.push('ñ');
            continue;
        }
        for d in std::iter::once(ch).nfd() {
            if is_combining_mark(d) {
                continue;
            }
            if d.is_alphanumeric() {
                out.push(d);
            } else if !out.ends_with(' ') && !out.is_empty() {
                out.push(' ');
            }
        }
    }
    while out.ends_with(' ') {
        out.pop();
    }
    out
}

/// Letra de la sección (índice lateral tipo Niagara) a la que pertenece una etiqueta.
pub fn section_of(label: &str) -> char {
    match normalize(label).chars().next() {
        Some('ñ') => 'Ñ',
        Some(c) if c.is_ascii_lowercase() => c.to_ascii_uppercase(),
        _ => SECTION_OTHER,
    }
}

/// Peso de colación: espacio < dígitos < a..n < ñ < o..z < resto.
fn weight(c: char) -> u32 {
    match c {
        ' ' => 0,
        '0'..='9' => 1 + (c as u32 - '0' as u32),
        'ñ' => 20 + 13 * 2 + 1,
        'a'..='z' => 20 + (c as u32 - 'a' as u32) * 2,
        _ => 1000 + c as u32,
    }
}

fn section_rank(section: char) -> u32 {
    match section {
        SECTION_OTHER => u32::MAX,
        c => weight(c.to_lowercase().next().unwrap_or(c)),
    }
}

struct Entry {
    original: String,
    norm: String,
    words: Vec<String>,
    initials: String,
    compact: String,
    section: char,
    sort_key: Vec<u32>,
}

impl Entry {
    fn new(label: &str) -> Self {
        let norm = normalize(label);
        let words: Vec<String> = norm.split(' ').filter(|w| !w.is_empty()).map(String::from).collect();
        let initials = words.iter().filter_map(|w| w.chars().next()).collect();
        let compact = norm.replace(' ', "");
        let section = section_of(label);
        let sort_key = norm.chars().map(weight).collect();
        Entry { original: label.to_string(), norm, words, initials, compact, section, sort_key }
    }

    fn cmp_alpha(&self, other: &Entry) -> Ordering {
        section_rank(self.section)
            .cmp(&section_rank(other.section))
            .then_with(|| self.sort_key.cmp(&other.sort_key))
            .then_with(|| self.original.cmp(&other.original))
    }

    /// Puntuación de coincidencia (0 = no coincide). Mayor es mejor.
    fn score(&self, q: &str, q_words: &[&str]) -> u32 {
        if self.norm == q {
            return 1000;
        }
        if self.norm.starts_with(q) {
            return 900;
        }
        if let Some(i) = self.words.iter().position(|w| w.starts_with(q)) {
            return 800u32.saturating_sub(i as u32);
        }
        let q_compact: String = q_words.concat();
        if q_words.len() == 1 && q.chars().count() >= 2 && self.initials.starts_with(q) {
            return 700;
        }
        if q_words.len() > 1
            && q_words.iter().all(|t| self.words.iter().any(|w| w.starts_with(t)))
        {
            return 650;
        }
        if let Some(pos) = self.norm.find(q) {
            return 600u32.saturating_sub(pos.min(100) as u32);
        }
        if q_compact.chars().count() >= 2 {
            if let Some(gaps) = subsequence_gaps(&q_compact, &self.compact) {
                return 300u32.saturating_sub(gaps.min(200));
            }
        }
        0
    }
}

/// Si `needle` es subsecuencia de `hay` (empezando por su primera letra),
/// devuelve cuántos caracteres se saltaron; si no, `None`.
fn subsequence_gaps(needle: &str, hay: &str) -> Option<u32> {
    let mut n = needle.chars().peekable();
    let mut h = hay.chars();
    // La primera letra debe coincidir para evitar resultados absurdos.
    if n.next()? != h.next()? {
        return None;
    }
    let mut gaps = 0u32;
    for c in h {
        match n.peek() {
            None => break,
            Some(&want) if want == c => {
                n.next();
            }
            Some(_) => gaps += 1,
        }
    }
    if n.peek().is_none() {
        Some(gaps)
    } else {
        None
    }
}

/// Índice inmutable de etiquetas. Los índices que devuelve se refieren a la
/// posición en la lista original pasada a [`AppIndex::new`].
pub struct AppIndex {
    entries: Vec<Entry>,
    alpha: Vec<usize>,
    alpha_pos: Vec<usize>,
    usage: Vec<f32>,
}

impl AppIndex {
    pub fn new<S: AsRef<str>>(labels: &[S]) -> Self {
        let entries: Vec<Entry> = labels.iter().map(|l| Entry::new(l.as_ref())).collect();
        let mut alpha: Vec<usize> = (0..entries.len()).collect();
        alpha.sort_by(|&a, &b| entries[a].cmp_alpha(&entries[b]));
        let mut alpha_pos = vec![0; entries.len()];
        for (pos, &i) in alpha.iter().enumerate() {
            alpha_pos[i] = pos;
        }
        let usage = vec![0.0; entries.len()];
        AppIndex { entries, alpha, alpha_pos, usage }
    }

    pub fn len(&self) -> usize {
        self.entries.len()
    }

    pub fn is_empty(&self) -> bool {
        self.entries.is_empty()
    }

    /// Orden alfabético (índices originales).
    pub fn alphabetical(&self) -> &[usize] {
        &self.alpha
    }

    /// Sección de cada etiqueta, en el orden original.
    pub fn sections(&self) -> Vec<char> {
        self.entries.iter().map(|e| e.section).collect()
    }

    /// Puntuaciones de uso (orden original) para desempatar resultados.
    /// Se ignora si la longitud no coincide.
    pub fn set_usage(&mut self, usage: &[f32]) {
        if usage.len() == self.entries.len() {
            self.usage = usage.to_vec();
        }
    }

    /// Resultados ordenados por relevancia, luego por uso, luego alfabéticamente.
    /// Consulta vacía => lista alfabética completa.
    pub fn search(&self, query: &str, limit: usize) -> Vec<usize> {
        let q = normalize(query);
        if q.is_empty() {
            return self.alpha.iter().copied().take(limit).collect();
        }
        let q_words: Vec<&str> = q.split(' ').filter(|w| !w.is_empty()).collect();
        let mut hits: Vec<(u32, usize)> = self
            .entries
            .iter()
            .enumerate()
            .filter_map(|(i, e)| match e.score(&q, &q_words) {
                0 => None,
                s => Some((s, i)),
            })
            .collect();
        hits.sort_by(|&(sa, a), &(sb, b)| {
            sb.cmp(&sa)
                .then_with(|| self.usage[b].partial_cmp(&self.usage[a]).unwrap_or(Ordering::Equal))
                .then_with(|| self.alpha_pos[a].cmp(&self.alpha_pos[b]))
        });
        hits.into_iter().map(|(_, i)| i).take(limit).collect()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn labels() -> Vec<&'static str> {
        vec![
            "WhatsApp", "Cámara", "Google Maps", "Gmail", "Ñu Viajes", "Notas", "Obsidian",
            "2048", "YouTube", "Calculadora", "Configuración", "Galería", "Música", "Mi Fit",
            "Spotify", "Teléfono", "Chrome", "Calendario",
        ]
    }

    fn names(idx: &AppIndex, ls: &[&str], q: &str) -> Vec<String> {
        idx.search(q, 50).into_iter().map(|i| ls[i].to_string()).collect()
    }

    #[test]
    fn normaliza_acentos_y_mantiene_enie() {
        assert_eq!(normalize("Cámara"), "camara");
        assert_eq!(normalize("Configuración  Sistema!"), "configuracion sistema");
        assert_eq!(normalize("Ñu-Viajes"), "ñu viajes");
        assert_eq!(normalize("  Hola  "), "hola");
    }

    #[test]
    fn secciones() {
        assert_eq!(section_of("Cámara"), 'C');
        assert_eq!(section_of("ñu"), 'Ñ');
        assert_eq!(section_of("2048"), '#');
        assert_eq!(section_of("小米"), '#');
        assert_eq!(section_of(""), '#');
        assert_eq!(section_of("Éxito"), 'E');
    }

    #[test]
    fn orden_alfabetico_espanol() {
        let ls = labels();
        let idx = AppIndex::new(&ls);
        let sorted: Vec<&str> = idx.alphabetical().iter().map(|&i| ls[i]).collect();
        let pos = |n: &str| sorted.iter().position(|s| *s == n).unwrap();
        // Ñ después de N y antes de O; "#" al final.
        assert!(pos("Notas") < pos("Ñu Viajes"));
        assert!(pos("Ñu Viajes") < pos("Obsidian"));
        assert_eq!(*sorted.last().unwrap(), "2048");
        // Acentos no alteran el orden: Calculadora < Calendario < Cámara
        assert!(pos("Calculadora") < pos("Calendario"));
        assert!(pos("Calendario") < pos("Cámara"));
    }

    #[test]
    fn busqueda_sin_acentos() {
        let ls = labels();
        let idx = AppIndex::new(&ls);
        assert_eq!(names(&idx, &ls, "camara")[0], "Cámara");
        assert_eq!(names(&idx, &ls, "TELEF")[0], "Teléfono");
    }

    #[test]
    fn busqueda_por_palabra_e_iniciales() {
        let ls = labels();
        let idx = AppIndex::new(&ls);
        assert_eq!(names(&idx, &ls, "maps")[0], "Google Maps");
        assert_eq!(names(&idx, &ls, "gm")[0], "Gmail"); // prefijo gana a iniciales
        assert!(names(&idx, &ls, "gm").contains(&"Google Maps".to_string()));
        assert_eq!(names(&idx, &ls, "wsp")[0], "WhatsApp");
        assert_eq!(names(&idx, &ls, "goo ma")[0], "Google Maps");
    }

    #[test]
    fn prefijo_antes_que_subcadena() {
        let ls = vec!["Mapas", "Google Maps", "Xmap"];
        let idx = AppIndex::new(&ls);
        assert_eq!(names(&idx, &ls, "map"), vec!["Mapas", "Google Maps", "Xmap"]);
    }

    #[test]
    fn uso_desempata() {
        let ls = vec!["Calendario", "Calculadora"];
        let mut idx = AppIndex::new(&ls);
        assert_eq!(names(&idx, &ls, "cal")[0], "Calculadora");
        idx.set_usage(&[5.0, 0.0]);
        assert_eq!(names(&idx, &ls, "cal")[0], "Calendario");
        idx.set_usage(&[1.0]); // longitud incorrecta: se ignora
        assert_eq!(names(&idx, &ls, "cal")[0], "Calendario");
    }

    #[test]
    fn consulta_vacia_y_sin_resultados() {
        let ls = labels();
        let idx = AppIndex::new(&ls);
        assert_eq!(idx.search("   ", 100).len(), ls.len());
        assert!(idx.search("zzzz", 100).is_empty());
        assert_eq!(idx.search("", 3).len(), 3);
    }

    #[test]
    fn indice_vacio() {
        let idx = AppIndex::new::<&str>(&[]);
        assert!(idx.is_empty());
        assert!(idx.search("a", 10).is_empty());
    }
}
