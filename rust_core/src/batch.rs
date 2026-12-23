//! Pipeline pemrosesan multi-balon paralel deterministik & pengurutan arah baca (`multi.js`).
//!
//! ## Keamanan Thread, Memori & Determinisme
//! - Pool thread `rayon` diinisialisasi satu kali via [`OnceLock`] dengan batas eksplisit
//!   [`MAX_BATCH_THREADS`] (`3` thread, dalam rentang aman 2–4 thread) agar puncak RAM dan
//!   suhu SoC HP Android tetap terkendali.
//! - Target yang ROI kerjanya **saling terpisah (disjoint)** diproses secara paralel di pool
//!   terbatas, sedangkan target yang ROI kerjanya **bertumpuk/berdekatan** dikelompokkan dalam
//!   satu komponen dan diproses berurutan memakai tumpukan `overlay`. Hasil paralel dijamin
//!   **identik byte-per-byte** dengan eksekusi serial.
//! - Mendukung pembatalan kooperatif melalui `AtomicBool` (`EngineError::Cancelled`, kode `-7`)
//!   beserta registri token aman untuk JNI (tanpa raw pointer).

use std::collections::HashMap;
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::{Arc, Mutex, OnceLock};

use rayon::prelude::*;

use crate::bubbles::{
    clean_patches_cancellable, find_region_cancellable, manual_rect_patches_cancellable, Balloon,
    Patch, Region,
};
use crate::cleaner::RoiRect;
use crate::{validate_rgba_buffer, EngineError};

/// Jumlah maksimum thread worker `rayon` (selaras `ArchitectureContracts.MAX_RAYON_BATCH_THREADS`).
pub const MAX_BATCH_THREADS: usize = 3;

static BATCH_POOL: OnceLock<rayon::ThreadPool> = OnceLock::new();

/// Mengembalikan referensi ke pool thread `rayon` terbatas (diinisialisasi sekali).
pub fn batch_pool() -> &'static rayon::ThreadPool {
    BATCH_POOL.get_or_init(|| {
        rayon::ThreadPoolBuilder::new()
            .num_threads(MAX_BATCH_THREADS)
            .thread_name(|idx| format!("inkora-batch-{idx}"))
            .build()
            .expect("gagal membuat rayon ThreadPool terbatas untuk Inkora")
    })
}

/// Cek cepat apakah flag pembatalan sudah aktif.
#[inline]
pub fn is_cancelled(cancel: Option<&AtomicBool>) -> bool {
    cancel.is_some_and(|flag| flag.load(Ordering::Relaxed))
}

/// Kembalikan `Err(EngineError::Cancelled)` jika flag pembatalan aktif.
#[inline]
pub fn check_cancel(cancel: Option<&AtomicBool>) -> Result<(), EngineError> {
    if is_cancelled(cancel) {
        Err(EngineError::Cancelled)
    } else {
        Ok(())
    }
}

// ---------------------------------------------------------------------------------------------
// Registri CancelToken aman untuk JNI (ID u64 -> Arc<AtomicBool>, bebas raw pointer)
// ---------------------------------------------------------------------------------------------

static NEXT_TOKEN_ID: AtomicU64 = AtomicU64::new(1);
static CANCEL_REGISTRY: OnceLock<Mutex<HashMap<u64, Arc<AtomicBool>>>> = OnceLock::new();

fn registry() -> &'static Mutex<HashMap<u64, Arc<AtomicBool>>> {
    CANCEL_REGISTRY.get_or_init(|| Mutex::new(HashMap::new()))
}

/// Membuat token pembatalan baru untuk dipakai oleh coroutine Kotlin via JNI.
pub fn create_cancel_token() -> u64 {
    let id = NEXT_TOKEN_ID.fetch_add(1, Ordering::Relaxed);
    if let Ok(mut map) = registry().lock() {
        map.insert(id, Arc::new(AtomicBool::new(false)));
    }
    id
}

/// Menandai token pembatalan sebagai batal (`true`).
pub fn signal_cancel_token(token_id: u64) {
    if token_id == 0 {
        return;
    }
    if let Ok(map) = registry().lock() {
        if let Some(flag) = map.get(&token_id) {
            flag.store(true, Ordering::Relaxed);
        }
    }
}

/// Melepas token dari registri setelah panggilan JNI selesai.
pub fn release_cancel_token(token_id: u64) {
    if token_id == 0 {
        return;
    }
    if let Ok(mut map) = registry().lock() {
        map.remove(&token_id);
    }
}

/// Mengambil klon `Arc<AtomicBool>` dari ID token (`0` berarti tanpa pembatalan).
pub fn lookup_cancel_token(token_id: u64) -> Option<Arc<AtomicBool>> {
    if token_id == 0 {
        return None;
    }
    registry()
        .lock()
        .ok()
        .and_then(|map| map.get(&token_id).cloned())
}

// ---------------------------------------------------------------------------------------------
// Pengurutan arah baca (multi.js finishBox)
// ---------------------------------------------------------------------------------------------

/// Port pengurutan arah baca `ltr` / `rtl` dari `multi.js` (`finishBox`).
///
/// Setiap elemen `items` adalah `(center_x, center_y, height)`.
/// Mengelompokkan balon ke baris yang sama bila `b.y - first.y < min(b.h, first.h) * 0.42`,
/// lalu mengurutkan tiap baris dari kiri ke kanan (`rtl = false`) atau kanan ke kiri (`rtl = true`).
pub fn reading_order(items: &[(f64, f64, f64)], rtl: bool) -> Vec<usize> {
    let mut remaining: Vec<usize> = (0..items.len()).collect();
    let mut ordered = Vec::with_capacity(items.len());

    while !remaining.is_empty() {
        remaining.sort_by(|&a, &b| {
            items[a]
                .1
                .partial_cmp(&items[b].1)
                .unwrap_or(std::cmp::Ordering::Equal)
                .then_with(|| a.cmp(&b))
        });
        let first_idx = remaining[0];
        let first = items[first_idx];
        let mut line: Vec<usize> = remaining
            .iter()
            .copied()
            .filter(|&idx| {
                if idx == first_idx {
                    return true;
                }
                let b = items[idx];
                b.1 - first.1 < b.2.min(first.2) * 0.42
            })
            .collect();
        line.sort_by(|&a, &b| {
            let cmp = if rtl {
                items[b].0.partial_cmp(&items[a].0)
            } else {
                items[a].0.partial_cmp(&items[b].0)
            };
            cmp.unwrap_or(std::cmp::Ordering::Equal)
                .then_with(|| a.cmp(&b))
        });
        for idx in line {
            ordered.push(idx);
            if let Some(pos) = remaining.iter().position(|&r| r == idx) {
                remaining.remove(pos);
            }
        }
    }
    ordered
}

/// Mengurutkan slice [`Balloon`] di tempat berdasarkan arah baca (`ltr` / `rtl`).
pub fn sort_balloons_reading_order(balloons: &mut [Balloon], rtl: bool) {
    let keys: Vec<(f64, f64, f64)> = balloons.iter().map(|b| (b.x, b.y, b.h)).collect();
    let order = reading_order(&keys, rtl);
    let mut sorted = Vec::with_capacity(balloons.len());
    for idx in order {
        sorted.push(balloons[idx].clone());
    }
    balloons.clone_from_slice(&sorted);
}

// ---------------------------------------------------------------------------------------------
// Pipeline pembersihan multi-balon (paralel deterministik)
// ---------------------------------------------------------------------------------------------

/// Satu target pembersihan dalam batch multi-balon.
#[derive(Debug, Clone)]
pub enum BatchTarget {
    /// Balon hasil `bubbles::scan` / `bubbles::find`.
    Balloon(Box<Balloon>),
    /// Region hasil `bubbles::find_region` (`Balloon` atau fallback `Cleaner`).
    Region(Box<Region>),
    /// Kotak area manual (`manualRegion` di `multi.js`, koordinat titik tengah & ukuran).
    ManualRect { x: f64, y: f64, w: f64, h: f64 },
}

/// Spesifikasi mentah untuk panggilan batch satu-shot dari JNI (titik ketuk atau kotak manual).
#[derive(Debug, Clone, Copy, PartialEq)]
pub enum BatchJobSpec {
    /// Deteksi & bersihkan balon pada titik `(x, y)` dengan toleransi `tol` & `seal`.
    Seed { x: f64, y: f64, tol: u8, seal: u32 },
    /// Bersihkan kotak manual `(cx, cy, w, h)` memakai gradien harmonik.
    ManualRect { x: f64, y: f64, w: f64, h: f64 },
}

/// Ringkasan hasil pembersihan batch.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct BatchCleanSummary {
    /// Jumlah target yang berhasil dibersihkan (menghasilkan minimal 1 patch).
    pub cleaned_count: usize,
    /// Jumlah total ubin patch yang ditulis ke halaman.
    pub patch_count: usize,
    /// Kotak gabungan seluruh area halaman yang berubah (untuk Undo ROI patch).
    pub dirty_roi: Option<RoiRect>,
}

fn clamp_roi(x0: f64, y0: f64, x1: f64, y1: f64, pw: u32, ph: u32) -> RoiRect {
    let lx = x0.floor().clamp(0.0, pw as f64) as u32;
    let ly = y0.floor().clamp(0.0, ph as f64) as u32;
    let rx = x1.ceil().clamp(lx as f64, pw as f64) as u32;
    let ry = y1.ceil().clamp(ly as f64, ph as f64) as u32;
    RoiRect {
        x: lx,
        y: ly,
        w: rx.saturating_sub(lx),
        h: ry.saturating_sub(ly),
    }
}

fn target_working_roi(target: &BatchTarget, pw: u32, ph: u32) -> RoiRect {
    match target {
        BatchTarget::Balloon(b) => clamp_roi(
            b.x - b.w * 0.56,
            b.y - b.h * 0.56,
            b.x + b.w * 0.56 + 2.0,
            b.y + b.h * 0.56 + 2.0,
            pw,
            ph,
        ),
        BatchTarget::Region(r) => match r.as_ref() {
            Region::Balloon(b) => clamp_roi(
                b.x - b.w * 0.56,
                b.y - b.h * 0.56,
                b.x + b.w * 0.56 + 2.0,
                b.y + b.h * 0.56 + 2.0,
                pw,
                ph,
            ),
            Region::Plain(d) => d.roi,
        },
        BatchTarget::ManualRect { x, y, w, h } => clamp_roi(
            x - w / 2.0 - 16.0,
            y - h / 2.0 - 16.0,
            x + w / 2.0 + 16.0,
            y + h / 2.0 + 16.0,
            pw,
            ph,
        ),
    }
}

#[inline]
fn rois_overlap(a: RoiRect, b: RoiRect) -> bool {
    if a.w == 0 || a.h == 0 || b.w == 0 || b.h == 0 {
        return false;
    }
    a.x < b.x.saturating_add(b.w)
        && b.x < a.x.saturating_add(a.w)
        && a.y < b.y.saturating_add(b.h)
        && b.y < a.y.saturating_add(a.h)
}

fn union_roi(a: Option<RoiRect>, b: RoiRect) -> Option<RoiRect> {
    if b.w == 0 || b.h == 0 {
        return a;
    }
    match a {
        None => Some(b),
        Some(prev) => {
            let x0 = prev.x.min(b.x);
            let y0 = prev.y.min(b.y);
            let x1 = prev.x.saturating_add(prev.w).max(b.x.saturating_add(b.w));
            let y1 = prev.y.saturating_add(prev.h).max(b.y.saturating_add(b.h));
            Some(RoiRect {
                x: x0,
                y: y0,
                w: x1.saturating_sub(x0),
                h: y1.saturating_sub(y0),
            })
        }
    }
}

fn clean_single_target(
    page: &[u8],
    pw: u32,
    ph: u32,
    overlay: &[Patch],
    target: &BatchTarget,
    cancel: Option<&AtomicBool>,
) -> Result<Vec<Patch>, EngineError> {
    check_cancel(cancel)?;
    match target {
        BatchTarget::Balloon(b) => clean_patches_cancellable(page, pw, ph, overlay, b, cancel),
        BatchTarget::Region(r) => match r.as_ref() {
            Region::Balloon(b) => clean_patches_cancellable(page, pw, ph, overlay, b, cancel),
            Region::Plain(_) => r.clean_patches(page, pw, ph, overlay),
        },
        BatchTarget::ManualRect { x, y, w, h } => {
            manual_rect_patches_cancellable(page, pw, ph, overlay, *x, *y, *w, *h, cancel)
        }
    }
}

/// Kelompokkan indeks target menjadi komponen terhubung berdasarkan tumpang-tindih ROI.
/// Di dalam setiap kelompok, urutan indeks asli selalu dipertahankan.
fn partition_overlap_groups(rois: &[RoiRect]) -> Vec<Vec<usize>> {
    let n = rois.len();
    let mut parent: Vec<usize> = (0..n).collect();
    fn find_root(parent: &mut [usize], mut x: usize) -> usize {
        while parent[x] != x {
            parent[x] = parent[parent[x]];
            x = parent[x];
        }
        x
    }
    for i in 0..n {
        for j in (i + 1)..n {
            if rois_overlap(rois[i], rois[j]) {
                let ra = find_root(&mut parent, i);
                let rb = find_root(&mut parent, j);
                if ra != rb {
                    let (lo, hi) = if ra < rb { (ra, rb) } else { (rb, ra) };
                    parent[hi] = lo;
                }
            }
        }
    }
    let mut groups_map: HashMap<usize, Vec<usize>> = HashMap::new();
    for i in 0..n {
        let r = find_root(&mut parent, i);
        groups_map.entry(r).or_default().push(i);
    }
    let mut keys: Vec<usize> = groups_map.keys().copied().collect();
    keys.sort_unstable();
    keys.into_iter()
        .map(|k| groups_map.remove(&k).unwrap_or_default())
        .collect()
}

/// Eksekusi serial murni sebagai acuan kebenaran (dipakai juga oleh tes determinisme).
pub fn batch_clean_serial(
    page: &mut [u8],
    pw: u32,
    ph: u32,
    targets: &[BatchTarget],
    cancel: Option<&AtomicBool>,
) -> Result<BatchCleanSummary, EngineError> {
    validate_rgba_buffer(page.len(), pw, ph, None)?;
    check_cancel(cancel)?;

    let mut all_patches: Vec<Patch> = Vec::new();
    let mut cleaned_count = 0usize;
    for target in targets {
        check_cancel(cancel)?;
        let patches = clean_single_target(page, pw, ph, &all_patches, target, cancel)?;
        if !patches.is_empty() {
            cleaned_count += 1;
            all_patches.extend(patches);
        }
    }
    check_cancel(cancel)?;
    let mut dirty_roi = None;
    for p in &all_patches {
        p.apply_to(page, pw, ph)?;
        dirty_roi = union_roi(dirty_roi, p.roi);
    }
    Ok(BatchCleanSummary {
        cleaned_count,
        patch_count: all_patches.len(),
        dirty_roi,
    })
}

/// Pipeline pembersihan multi-balon paralel di pool `rayon` terbatas ([`MAX_BATCH_THREADS`]).
///
/// Kelompok target yang ROI-nya saling terpisah dieksekusi paralel tanpa *race condition*,
/// sedangkan kelompok yang bertumpuk dieksekusi berurutan dengan tumpukan `overlay`.
/// Bila dibatalkan sebelum selesai, buffer `page` tidak dimutasi sebagian (`Err(Cancelled)`).
pub fn batch_clean_in_place(
    page: &mut [u8],
    pw: u32,
    ph: u32,
    targets: &[BatchTarget],
    cancel: Option<&AtomicBool>,
) -> Result<BatchCleanSummary, EngineError> {
    validate_rgba_buffer(page.len(), pw, ph, None)?;
    check_cancel(cancel)?;
    if targets.is_empty() {
        return Ok(BatchCleanSummary {
            cleaned_count: 0,
            patch_count: 0,
            dirty_roi: None,
        });
    }

    let rois: Vec<RoiRect> = targets
        .iter()
        .map(|t| target_working_roi(t, pw, ph))
        .collect();
    let groups = partition_overlap_groups(&rois);

    let page_ref: &[u8] = page;
    let group_results: Result<Vec<(usize, Vec<Patch>)>, EngineError> = batch_pool().install(|| {
        groups
            .par_iter()
            .map(|group| {
                let mut local_patches: Vec<Patch> = Vec::new();
                let mut local_cleaned = 0usize;
                for &idx in group {
                    check_cancel(cancel)?;
                    let patches = clean_single_target(
                        page_ref,
                        pw,
                        ph,
                        &local_patches,
                        &targets[idx],
                        cancel,
                    )?;
                    if !patches.is_empty() {
                        local_cleaned += 1;
                        local_patches.extend(patches);
                    }
                }
                Ok((local_cleaned, local_patches))
            })
            .collect()
    });

    let results = group_results?;
    check_cancel(cancel)?;

    let mut cleaned_count = 0usize;
    let mut patch_count = 0usize;
    let mut dirty_roi = None;
    for (cnt, patches) in results {
        cleaned_count += cnt;
        patch_count += patches.len();
        for p in &patches {
            p.apply_to(page, pw, ph)?;
            dirty_roi = union_roi(dirty_roi, p.roi);
        }
    }

    Ok(BatchCleanSummary {
        cleaned_count,
        patch_count,
        dirty_roi,
    })
}

/// Pintasan satu-shot dari daftar [`BatchJobSpec`] (titik ketuk balon dan/atau kotak manual):
/// mendeteksi seluruh region pada gambar asli lalu membersihkan semuanya dalam satu panggilan batch.
pub fn batch_clean_specs_in_place(
    page: &mut [u8],
    pw: u32,
    ph: u32,
    specs: &[BatchJobSpec],
    cancel: Option<&AtomicBool>,
) -> Result<BatchCleanSummary, EngineError> {
    validate_rgba_buffer(page.len(), pw, ph, None)?;
    check_cancel(cancel)?;
    let mut targets = Vec::with_capacity(specs.len());
    for spec in specs {
        check_cancel(cancel)?;
        match *spec {
            BatchJobSpec::Seed { x, y, tol, seal } => {
                if let Some(reg) = find_region_cancellable(page, pw, ph, x, y, tol, seal, cancel)? {
                    targets.push(BatchTarget::Region(Box::new(reg)));
                }
            }
            BatchJobSpec::ManualRect { x, y, w, h } => {
                targets.push(BatchTarget::ManualRect { x, y, w, h });
            }
        }
    }
    batch_clean_in_place(page, pw, ph, &targets, cancel)
}
