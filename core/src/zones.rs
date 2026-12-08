//! Dónde colocar las franjas sensibles de cada borde sin pisar los gestos del sistema.
//!
//! Android reserva franjas en los bordes para su navegación por gestos (Atrás desde
//! los laterales, Inicio desde abajo) y la barra de estado arriba. HyperOS además
//! atrapa ahí los toques antes que cualquier superposición. Por eso las franjas de
//! OneTarget se colocan **justo por dentro** de esas zonas y nunca se solapan con ellas:
//! los gestos del sistema siguen funcionando exactamente igual.

use crate::pie::{EDGE_BOTTOM, EDGE_LEFT, EDGE_RIGHT, EDGE_TOP};

/// Zonas reservadas por el sistema, en píxeles desde cada borde de la pantalla.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub struct Reserved {
    pub left: i32,
    pub top: i32,
    pub right: i32,
    pub bottom: i32,
}

/// Rectángulo en coordenadas absolutas de pantalla.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Zone {
    pub x: i32,
    pub y: i32,
    pub w: i32,
    pub h: i32,
}

impl Zone {
    pub fn is_empty(&self) -> bool {
        self.w <= 0 || self.h <= 0
    }
}

/// Franja para `edge` en una pantalla de `screen_w` x `screen_h`.
///
/// * `reserved`: zonas de gestos del sistema (y barra de estado en `top`).
/// * `thickness`: grosor de la franja.
/// * `extra`: separación adicional hacia dentro elegida por el usuario.
///
/// Las franjas laterales no invaden la barra de estado ni la zona del gesto Inicio,
/// y las horizontales no invaden las zonas del gesto Atrás. Devuelve `None` si no cabe.
pub fn edge_zone(edge: i32, screen_w: i32, screen_h: i32, reserved: Reserved, thickness: i32, extra: i32) -> Option<Zone> {
    let r = Reserved {
        left: reserved.left.max(0),
        top: reserved.top.max(0),
        right: reserved.right.max(0),
        bottom: reserved.bottom.max(0),
    };
    let t = thickness.max(1);
    let extra = extra.max(0);
    let zone = match edge {
        EDGE_LEFT => Zone { x: r.left + extra, y: r.top, w: t, h: screen_h - r.top - r.bottom },
        EDGE_RIGHT => Zone { x: screen_w - r.right - extra - t, y: r.top, w: t, h: screen_h - r.top - r.bottom },
        EDGE_TOP => Zone { x: r.left, y: r.top + extra, w: screen_w - r.left - r.right, h: t },
        EDGE_BOTTOM => Zone { x: r.left, y: screen_h - r.bottom - extra - t, w: screen_w - r.left - r.right, h: t },
        _ => return None,
    };
    let inside = zone.x >= 0 && zone.y >= 0 && zone.x + zone.w <= screen_w && zone.y + zone.h <= screen_h;
    if zone.is_empty() || !inside {
        None
    } else {
        Some(zone)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const W: i32 = 1220;
    const H: i32 = 2712;
    // Gestos típicos: Atrás 60 px por lado, Inicio 90 px abajo, barra de estado 110 px.
    const R: Reserved = Reserved { left: 60, top: 110, right: 60, bottom: 90 };

    fn overlaps(a: Zone, x0: i32, y0: i32, x1: i32, y1: i32) -> bool {
        a.x < x1 && a.x + a.w > x0 && a.y < y1 && a.y + a.h > y0
    }

    #[test]
    fn lateral_justo_por_dentro_del_gesto_atras() {
        let z = edge_zone(EDGE_LEFT, W, H, R, 40, 0).unwrap();
        assert_eq!(z, Zone { x: 60, y: 110, w: 40, h: H - 110 - 90 });
        let z = edge_zone(EDGE_RIGHT, W, H, R, 40, 0).unwrap();
        assert_eq!(z.x + z.w, W - 60);
    }

    #[test]
    fn separacion_extra() {
        assert_eq!(edge_zone(EDGE_LEFT, W, H, R, 40, 20).unwrap().x, 80);
        assert_eq!(edge_zone(EDGE_RIGHT, W, H, R, 40, 20).unwrap().x, W - 60 - 20 - 40);
        assert_eq!(edge_zone(EDGE_BOTTOM, W, H, R, 40, 20).unwrap().y, H - 90 - 20 - 40);
        assert_eq!(edge_zone(EDGE_TOP, W, H, R, 40, 20).unwrap().y, 130);
    }

    #[test]
    fn ninguna_franja_pisa_zonas_del_sistema() {
        for edge in [EDGE_LEFT, EDGE_RIGHT, EDGE_TOP, EDGE_BOTTOM] {
            let z = edge_zone(edge, W, H, R, 40, 0).unwrap();
            assert!(!overlaps(z, 0, 0, R.left, H), "edge {edge} pisa Atrás izquierdo");
            assert!(!overlaps(z, W - R.right, 0, W, H), "edge {edge} pisa Atrás derecho");
            assert!(!overlaps(z, 0, 0, W, R.top), "edge {edge} pisa la barra de estado");
            assert!(!overlaps(z, 0, H - R.bottom, W, H), "edge {edge} pisa el gesto Inicio");
        }
    }

    #[test]
    fn navegacion_por_botones_pega_al_borde() {
        let r = Reserved { left: 0, top: 110, right: 0, bottom: 130 };
        assert_eq!(edge_zone(EDGE_LEFT, W, H, r, 40, 0).unwrap().x, 0);
        assert_eq!(edge_zone(EDGE_RIGHT, W, H, r, 40, 0).unwrap().x, W - 40);
    }

    #[test]
    fn valores_invalidos() {
        assert_eq!(edge_zone(99, W, H, R, 40, 0), None);
        assert_eq!(edge_zone(EDGE_LEFT, 100, 100, Reserved { left: 90, ..R }, 40, 0), None);
        let neg = Reserved { left: -5, top: -5, right: -5, bottom: -5 };
        assert_eq!(edge_zone(EDGE_LEFT, W, H, neg, 40, -3).unwrap(), Zone { x: 0, y: 0, w: 40, h: H });
    }
}
