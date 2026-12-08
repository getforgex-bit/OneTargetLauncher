//! Ranking por uso con decaimiento exponencial ("frecencia").
//!
//! Cada app guarda (puntuación, último uso). La puntuación se reduce a la mitad
//! cada `half_life_ms`, así que lo que usas hoy pesa más que lo que usaste hace un mes.

/// Puntuación actual, aplicando el decaimiento desde `last_ms` hasta `now_ms`.
pub fn decayed(score: f32, last_ms: i64, now_ms: i64, half_life_ms: i64) -> f32 {
    if score <= 0.0 || half_life_ms <= 0 {
        return score.max(0.0);
    }
    let elapsed = (now_ms - last_ms).max(0) as f64;
    (score as f64 * 0.5f64.powf(elapsed / half_life_ms as f64)) as f32
}

/// Nueva puntuación tras abrir la app ahora.
pub fn bump(score: f32, last_ms: i64, now_ms: i64, half_life_ms: i64) -> f32 {
    decayed(score, last_ms, now_ms, half_life_ms) + 1.0
}

/// Índices de las apps con uso, de más a menos usadas (máximo `limit`).
pub fn rank(scores: &[f32], last_ms: &[i64], now_ms: i64, half_life_ms: i64, limit: usize) -> Vec<usize> {
    let mut v: Vec<(f32, usize)> = scores
        .iter()
        .zip(last_ms)
        .enumerate()
        .map(|(i, (&s, &l))| (decayed(s, l, now_ms, half_life_ms), i))
        .filter(|(s, _)| *s > 0.01)
        .collect();
    v.sort_by(|a, b| b.0.partial_cmp(&a.0).unwrap_or(std::cmp::Ordering::Equal).then(a.1.cmp(&b.1)));
    v.into_iter().map(|(_, i)| i).take(limit).collect()
}

#[cfg(test)]
mod tests {
    use super::*;
    const DAY: i64 = 86_400_000;

    #[test]
    fn decae_a_la_mitad() {
        assert!((decayed(8.0, 0, 7 * DAY, 7 * DAY) - 4.0).abs() < 1e-4);
        assert_eq!(decayed(8.0, 0, 0, 7 * DAY), 8.0);
        assert_eq!(decayed(-1.0, 0, 0, 7 * DAY), 0.0);
        // Reloj hacia atrás: no sube.
        assert_eq!(decayed(8.0, 10 * DAY, 0, 7 * DAY), 8.0);
    }

    #[test]
    fn bump_suma_uno() {
        assert_eq!(bump(0.0, 0, 0, DAY), 1.0);
        assert!((bump(2.0, 0, DAY, DAY) - 2.0).abs() < 1e-4);
    }

    #[test]
    fn rank_prefiere_reciente() {
        let now = 30 * DAY;
        // App 0: mucho uso hace un mes. App 1: algo de uso hoy. App 2: nunca.
        let scores = [10.0, 3.0, 0.0];
        let last = [0, now, 0];
        assert_eq!(rank(&scores, &last, now, 7 * DAY, 10), vec![1, 0]);
        assert_eq!(rank(&scores, &last, now, 7 * DAY, 1), vec![1]);
    }

    #[test]
    fn rank_longitudes_distintas_no_falla() {
        assert_eq!(rank(&[1.0, 2.0], &[0], 0, DAY, 10), vec![0]);
    }
}
