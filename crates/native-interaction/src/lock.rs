use std::time::Duration;

use tokio::sync::Mutex;
use tokio::time::Instant;

use crate::contract::{CapabilityError, CapabilityErrorCode, ControlLockLease, ControlLockStatus};

pub const DEFAULT_LOCK_TTL_MS: u64 = 15_000;
pub const MAX_LOCK_TTL_MS: u64 = 60_000;

#[derive(Debug, Clone)]
struct ActiveLease {
    lease_id: String,
    execution_id: String,
    reason: String,
    ttl_ms: u64,
    expires_at: Instant,
    interrupted: bool,
}

#[derive(Default)]
pub struct ControlLockManager {
    active: Mutex<Option<ActiveLease>>,
}

impl ControlLockManager {
    pub fn new() -> Self {
        Self::default()
    }

    pub async fn acquire(
        &self,
        execution_id: &str,
        reason: &str,
        requested_ttl_ms: Option<u64>,
    ) -> Result<ControlLockLease, CapabilityError> {
        if execution_id.trim().is_empty() || reason.trim().is_empty() {
            return Err(CapabilityError {
                code: CapabilityErrorCode::InvalidRequest,
                message: "executionId and reason are required to acquire desktop control lock."
                    .to_string(),
                retryable: false,
                recovery_hint: None,
            });
        }

        let ttl_ms = requested_ttl_ms
            .unwrap_or(DEFAULT_LOCK_TTL_MS)
            .clamp(1_000, MAX_LOCK_TTL_MS);
        let now = Instant::now();

        let mut guard = self.active.lock().await;
        if let Some(existing) = guard.as_ref() {
            if existing.expires_at > now && !existing.interrupted {
                return Err(CapabilityError {
                    code: CapabilityErrorCode::ControlLockContended,
                    message: format!(
                        "Desktop control lock is currently held by execution '{}'.",
                        existing.execution_id
                    ),
                    retryable: true,
                    recovery_hint: Some(
                        "Wait for the active interactive step to finish or release the lock."
                            .to_string(),
                    ),
                });
            }
        }

        let lease_id = generate_random_id("lease")?;
        let expires_at = now + Duration::from_millis(ttl_ms);
        let lease = ActiveLease {
            lease_id: lease_id.clone(),
            execution_id: execution_id.to_string(),
            reason: reason.to_string(),
            ttl_ms,
            expires_at,
            interrupted: false,
        };
        *guard = Some(lease);

        Ok(ControlLockLease {
            lease_id,
            execution_id: execution_id.to_string(),
            reason: reason.to_string(),
            ttl_ms,
            expires_in_ms: ttl_ms,
        })
    }

    pub async fn heartbeat(
        &self,
        execution_id: &str,
        lease_id: &str,
    ) -> Result<ControlLockLease, CapabilityError> {
        let now = Instant::now();
        let mut guard = self.active.lock().await;
        let active = guard.as_mut().ok_or_else(lock_required_error)?;

        validate_lease_match(active, execution_id, lease_id, now)?;
        active.expires_at = now + Duration::from_millis(active.ttl_ms);

        Ok(ControlLockLease {
            lease_id: active.lease_id.clone(),
            execution_id: active.execution_id.clone(),
            reason: active.reason.clone(),
            ttl_ms: active.ttl_ms,
            expires_in_ms: active.ttl_ms,
        })
    }

    pub async fn verify_active_lease(
        &self,
        execution_id: &str,
        lease_id: Option<&str>,
    ) -> Result<(), CapabilityError> {
        let lease_id = lease_id
            .filter(|id| !id.trim().is_empty())
            .ok_or_else(lock_required_error)?;
        let now = Instant::now();
        let mut guard = self.active.lock().await;
        let active = guard.as_ref().ok_or_else(lock_required_error)?;

        match validate_lease_match(active, execution_id, lease_id, now) {
            Ok(()) => Ok(()),
            Err(err) => {
                if err.code == CapabilityErrorCode::ControlLockRequired {
                    // Clear expired lease eagerly.
                    if active.expires_at <= now {
                        *guard = None;
                    }
                }
                Err(err)
            }
        }
    }

    pub async fn release(&self, execution_id: &str, lease_id: &str) -> Result<(), CapabilityError> {
        let now = Instant::now();
        let mut guard = self.active.lock().await;
        let active = guard.as_ref().ok_or_else(lock_required_error)?;

        if active.execution_id != execution_id || active.lease_id != lease_id {
            return Err(lock_required_error());
        }
        if active.expires_at <= now {
            *guard = None;
            return Ok(());
        }
        *guard = None;
        Ok(())
    }

    /// Unconditionally clears any active lease (e.g., when the orchestrator process stops or crashes).
    pub async fn force_clear(&self) {
        *self.active.lock().await = None;
    }

    pub async fn interrupt(&self) -> ControlLockStatus {
        let mut guard = self.active.lock().await;
        if let Some(active) = guard.as_mut() {
            active.interrupted = true;
            ControlLockStatus {
                locked: false,
                execution_id: Some(active.execution_id.clone()),
                reason: Some(active.reason.clone()),
                interrupted: true,
                expires_in_ms: None,
            }
        } else {
            ControlLockStatus {
                locked: false,
                execution_id: None,
                reason: None,
                interrupted: false,
                expires_in_ms: None,
            }
        }
    }

    pub async fn status(&self) -> ControlLockStatus {
        let now = Instant::now();
        let mut guard = self.active.lock().await;
        let Some(active) = guard.as_ref() else {
            return ControlLockStatus {
                locked: false,
                execution_id: None,
                reason: None,
                interrupted: false,
                expires_in_ms: None,
            };
        };

        if active.expires_at <= now {
            *guard = None;
            return ControlLockStatus {
                locked: false,
                execution_id: None,
                reason: None,
                interrupted: false,
                expires_in_ms: None,
            };
        }

        if active.interrupted {
            return ControlLockStatus {
                locked: false,
                execution_id: Some(active.execution_id.clone()),
                reason: Some(active.reason.clone()),
                interrupted: true,
                expires_in_ms: None,
            };
        }

        ControlLockStatus {
            locked: true,
            execution_id: Some(active.execution_id.clone()),
            reason: Some(active.reason.clone()),
            interrupted: false,
            expires_in_ms: Some(active.expires_at.saturating_duration_since(now).as_millis() as u64),
        }
    }
}

fn validate_lease_match(
    active: &ActiveLease,
    execution_id: &str,
    lease_id: &str,
    now: Instant,
) -> Result<(), CapabilityError> {
    if active.execution_id != execution_id || active.lease_id != lease_id {
        return Err(lock_required_error());
    }
    if active.interrupted {
        return Err(CapabilityError {
            code: CapabilityErrorCode::ControlLockInterrupted,
            message: "Desktop control lock was interrupted by the user.".to_string(),
            retryable: false,
            recovery_hint: Some(
                "Resume or re-approve interactive execution before continuing.".to_string(),
            ),
        });
    }
    if active.expires_at <= now {
        return Err(lock_required_error());
    }
    Ok(())
}

fn lock_required_error() -> CapabilityError {
    CapabilityError {
        code: CapabilityErrorCode::ControlLockRequired,
        message: "A valid exclusive desktop control lease is required for interactive input."
            .to_string(),
        retryable: false,
        recovery_hint: Some(
            "Acquire a control lock via native.control_lock.acquire@1.".to_string(),
        ),
    }
}

pub fn generate_random_id(prefix: &str) -> Result<String, CapabilityError> {
    let mut bytes = [0u8; 16];
    getrandom::fill(&mut bytes).map_err(|err| CapabilityError {
        code: CapabilityErrorCode::InternalError,
        message: format!("Failed to generate secure identifier: {err}"),
        retryable: false,
        recovery_hint: None,
    })?;
    let hex: String = bytes.iter().map(|b| format!("{b:02x}")).collect();
    Ok(format!("{prefix}_{hex}"))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[tokio::test]
    async fn enforces_exclusive_lease_and_release() {
        let manager = ControlLockManager::new();
        let lease = manager
            .acquire("exec-1", "Visual click test", Some(5_000))
            .await
            .expect("first acquire should succeed");

        let contended = manager
            .acquire("exec-2", "Competing workflow", Some(5_000))
            .await
            .expect_err("second execution must be rejected while locked");
        assert_eq!(contended.code, CapabilityErrorCode::ControlLockContended);

        manager
            .verify_active_lease("exec-1", Some(&lease.lease_id))
            .await
            .expect("active lease should verify");

        manager
            .release("exec-1", &lease.lease_id)
            .await
            .expect("release should succeed");

        let missing = manager
            .verify_active_lease("exec-1", Some(&lease.lease_id))
            .await
            .expect_err("released lease must fail verification");
        assert_eq!(missing.code, CapabilityErrorCode::ControlLockRequired);
    }

    #[tokio::test]
    async fn user_interruption_blocks_subsequent_use() {
        let manager = ControlLockManager::new();
        let lease = manager
            .acquire("exec-1", "Interactive typing", Some(5_000))
            .await
            .expect("acquire");

        let status = manager.interrupt().await;
        assert!(status.interrupted);
        assert!(!status.locked);

        let err = manager
            .verify_active_lease("exec-1", Some(&lease.lease_id))
            .await
            .expect_err("interrupted lease must fail closed");
        assert_eq!(err.code, CapabilityErrorCode::ControlLockInterrupted);
    }
}
