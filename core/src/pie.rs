//! Geometría del menú circular (pie): dónde colocarlo y qué sector hay bajo el dedo.
//!
//! Convenciones: coordenadas de pantalla en píxeles, eje Y hacia abajo y ángulos
//! en grados medidos en sentido horario desde el eje +X (igual que `Canvas` en Android).

pub const EDGE_LEFT: i32 = 0;
pub const EDGE_RIGHT: i32 = 1;
pub const EDGE_TOP: i32 = 2;
pub const EDGE_BOTTOM: i32 = 3;

/// Ningún elemento bajo el dedo.
pub const HIT_NONE: i32 = -1;
/// Botón central ("más aplicaciones").
pub const HIT_CENTER: i32 = -2;

/// Rectángulo útil de la pantalla (excluye barras del sistema / notch).
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Bounds {
    pub left: f32,
    pub top: f32,
    pub right: f32,
    pub bottom: f32,
}

fn clamp_or_mid(v: f32, lo: f32, hi: f32) -> f32 {
    if lo > hi {
        (lo + hi) / 2.0
    } else {
        v.clamp(lo, hi)
    }
}

/// Calcula el centro del menú: pegado al borde desde el que se abrió, a la altura
/// (o anchura) del dedo, y siempre completamente visible dentro de `bounds`.
pub fn place_center(edge: i32, touch_x: f32, touch_y: f32, outer_r: f32, margin: f32, b: Bounds) -> (f32, f32) {
    let need = outer_r + margin;
    let (cx, cy) = match edge {
        EDGE_LEFT => (b.left + need, touch_y),
        EDGE_RIGHT => (b.right - need, touch_y),
        EDGE_TOP => (touch_x, b.top + need),
        EDGE_BOTTOM => (touch_x, b.bottom - need),
        _ => ((b.left + b.right) / 2.0, (b.top + b.bottom) / 2.0),
    };
    (
        clamp_or_mid(cx, b.left + need, b.right - need),
        clamp_or_mid(cy, b.top + need, b.bottom - need),
    )
}

/// Ángulo inicial para que el sector 0 quede centrado arriba (12 en punto).
pub fn start_angle(count: usize) -> f32 {
    if count == 0 {
        return -90.0;
    }
    -90.0 - 360.0 / count as f32 / 2.0
}

/// Sector bajo el punto (x, y).
///
/// * `inner_r`: radio del botón central.
/// * `outer_limit`: distancia máxima aceptada; `None` = sin límite (modo arrastre,
///   donde basta con la dirección del gesto).
pub fn hit_test(
    cx: f32,
    cy: f32,
    x: f32,
    y: f32,
    inner_r: f32,
    count: usize,
    start_deg: f32,
    outer_limit: Option<f32>,
) -> i32 {
    let dx = x - cx;
    let dy = y - cy;
    let d = (dx * dx + dy * dy).sqrt();
    if d <= inner_r {
        return HIT_CENTER;
    }
    if count == 0 {
        return HIT_NONE;
    }
    if let Some(limit) = outer_limit {
        if d > limit {
            return HIT_NONE;
        }
    }
    let angle = dy.atan2(dx).to_degrees();
    let rel = (angle - start_deg).rem_euclid(360.0);
    let sweep = 360.0 / count as f32;
    ((rel / sweep) as usize).min(count - 1) as i32
}

/// Selección mientras el dedo sigue apoyado tras la pulsación larga.
///
/// Hasta que el dedo no se aleja `arm_threshold` del punto inicial no se selecciona
/// nada: así soltar sin moverse deja el menú abierto para usarlo con toques.
#[allow(clippy::too_many_arguments)]
pub fn drag_hit(
    down_x: f32,
    down_y: f32,
    x: f32,
    y: f32,
    arm_threshold: f32,
    cx: f32,
    cy: f32,
    inner_r: f32,
    count: usize,
    start_deg: f32,
) -> i32 {
    let moved = ((x - down_x).powi(2) + (y - down_y).powi(2)).sqrt();
    if moved < arm_threshold {
        return HIT_NONE;
    }
    hit_test(cx, cy, x, y, inner_r, count, start_deg, None)
}

#[cfg(test)]
mod tests {
    use super::*;

    const B: Bounds = Bounds { left: 0.0, top: 100.0, right: 1080.0, bottom: 2300.0 };

    #[test]
    fn centro_se_separa_del_borde_izquierdo() {
        let (cx, cy) = place_center(EDGE_LEFT, 3.0, 1200.0, 400.0, 40.0, B);
        assert_eq!((cx, cy), (440.0, 1200.0));
    }

    #[test]
    fn centro_se_separa_del_borde_derecho() {
        let (cx, _) = place_center(EDGE_RIGHT, 1077.0, 1200.0, 400.0, 40.0, B);
        assert_eq!(cx, 640.0);
    }

    #[test]
    fn centro_se_limita_verticalmente() {
        let (_, cy) = place_center(EDGE_LEFT, 0.0, 120.0, 400.0, 40.0, B);
        assert_eq!(cy, 540.0);
        let (_, cy) = place_center(EDGE_LEFT, 0.0, 2290.0, 400.0, 40.0, B);
        assert_eq!(cy, 1860.0);
    }

    #[test]
    fn pantalla_demasiado_pequena_centra() {
        let small = Bounds { left: 0.0, top: 0.0, right: 300.0, bottom: 300.0 };
        assert_eq!(place_center(EDGE_LEFT, 0.0, 0.0, 400.0, 40.0, small), (150.0, 150.0));
    }

    #[test]
    fn borde_inferior_y_superior() {
        let (cx, cy) = place_center(EDGE_BOTTOM, 500.0, 2299.0, 400.0, 40.0, B);
        assert_eq!((cx, cy), (500.0, 1860.0));
        let (_, cy) = place_center(EDGE_TOP, 500.0, 101.0, 400.0, 40.0, B);
        assert_eq!(cy, 540.0);
    }

    #[test]
    fn centro_y_sectores() {
        let s = start_angle(4);
        // Botón central
        assert_eq!(hit_test(0.0, 0.0, 10.0, 10.0, 50.0, 4, s, Some(300.0)), HIT_CENTER);
        // Arriba = sector 0, derecha = 1, abajo = 2, izquierda = 3
        assert_eq!(hit_test(0.0, 0.0, 0.0, -200.0, 50.0, 4, s, Some(300.0)), 0);
        assert_eq!(hit_test(0.0, 0.0, 200.0, 0.0, 50.0, 4, s, Some(300.0)), 1);
        assert_eq!(hit_test(0.0, 0.0, 0.0, 200.0, 50.0, 4, s, Some(300.0)), 2);
        assert_eq!(hit_test(0.0, 0.0, -200.0, 0.0, 50.0, 4, s, Some(300.0)), 3);
    }

    #[test]
    fn fuera_del_limite_no_selecciona() {
        let s = start_angle(6);
        assert_eq!(hit_test(0.0, 0.0, 0.0, -400.0, 50.0, 6, s, Some(300.0)), HIT_NONE);
        assert_eq!(hit_test(0.0, 0.0, 0.0, -400.0, 50.0, 6, s, None), 0);
    }

    #[test]
    fn sin_apps_solo_centro() {
        assert_eq!(hit_test(0.0, 0.0, 0.0, -200.0, 50.0, 0, -90.0, None), HIT_NONE);
        assert_eq!(hit_test(0.0, 0.0, 0.0, 0.0, 50.0, 0, -90.0, None), HIT_CENTER);
    }

    #[test]
    fn todos_los_angulos_dan_sector_valido() {
        for n in 1..=8usize {
            let s = start_angle(n);
            for deg in 0..360 {
                let r = (deg as f32).to_radians();
                let h = hit_test(0.0, 0.0, 200.0 * r.cos(), 200.0 * r.sin(), 50.0, n, s, None);
                assert!((0..n as i32).contains(&h), "n={n} deg={deg} h={h}");
            }
        }
    }

    #[test]
    fn arrastre_requiere_armado() {
        let s = start_angle(4);
        // El dedo empieza en el borde, lejos del centro: sin moverse no selecciona.
        assert_eq!(drag_hit(5.0, 500.0, 8.0, 502.0, 30.0, 440.0, 500.0, 50.0, 4, s), HIT_NONE);
        // Al moverse hacia arriba-derecha se selecciona por dirección.
        assert_eq!(drag_hit(5.0, 500.0, 440.0, 200.0, 30.0, 440.0, 500.0, 50.0, 4, s), 0);
        // Llevar el dedo al centro abre "más aplicaciones".
        assert_eq!(drag_hit(5.0, 500.0, 440.0, 500.0, 30.0, 440.0, 500.0, 50.0, 4, s), HIT_CENTER);
    }
}
