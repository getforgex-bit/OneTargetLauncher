//! Núcleo de OneTarget.
//!
//! Toda la lógica que no depende de Android vive aquí y se prueba en el host
//! con `cargo test`. La capa Kotlin solo dibuja, gestiona ventanas y lanza apps.
//! El puente con la JVM está aislado en [`ffi`].

pub mod ffi;
pub mod library;
pub mod pie;
pub mod search;
pub mod usage;
pub mod zones;
