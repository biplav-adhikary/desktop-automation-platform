use std::collections::{HashMap, VecDeque};

use crate::contract::ElementFingerprint;

const MAX_ELEMENT_CACHE_SIZE: usize = 2048;

/// Bounded FIFO cache mapping opaque `elementRef` IDs back to structural fingerprints.
///
/// This prevents leaking raw OS pointers (`AXUIElementRef`) across the IPC boundary while
/// allowing subsequent actions to resolve recently inspected UI controls safely.
#[derive(Default)]
pub struct ElementCache {
    entries: HashMap<String, ElementFingerprint>,
    order: VecDeque<String>,
}

impl ElementCache {
    pub fn insert_batch(&mut self, items: Vec<(String, ElementFingerprint)>) {
        for (id, fp) in items {
            if !self.entries.contains_key(&id) {
                self.order.push_back(id.clone());
            }
            self.entries.insert(id, fp);
            while self.order.len() > MAX_ELEMENT_CACHE_SIZE {
                if let Some(oldest) = self.order.pop_front() {
                    self.entries.remove(&oldest);
                }
            }
        }
    }

    pub fn get(&self, element_ref: &str) -> Option<ElementFingerprint> {
        self.entries.get(element_ref).cloned()
    }
}
