use crate::contract::{ElementNode, ElementSelector};

/// Evaluates whether an accessibility node satisfies all specified fields of `selector`.
///
/// Unspecified (`None`) fields act as wildcards. Shared across all platform adapters and mocks.
pub fn node_matches_selector(node: &ElementNode, selector: &ElementSelector) -> bool {
    if let Some(ref role) = selector.role {
        if node.role != *role {
            return false;
        }
    }
    if let Some(ref subrole) = selector.subrole {
        if node.subrole.as_deref() != Some(subrole.as_str()) {
            return false;
        }
    }
    if let Some(ref title) = selector.title {
        if node.title.as_deref() != Some(title.as_str()) {
            return false;
        }
    }
    if let Some(ref label) = selector.label {
        if node.label.as_deref() != Some(label.as_str()) {
            return false;
        }
    }
    if let Some(ref identifier) = selector.identifier {
        if node.identifier.as_deref() != Some(identifier.as_str()) {
            return false;
        }
    }
    if let Some(ref value_sub) = selector.value_contains {
        let matched = node
            .value
            .as_deref()
            .is_some_and(|v| v.contains(value_sub.as_str()));
        if !matched {
            return false;
        }
    }
    true
}
