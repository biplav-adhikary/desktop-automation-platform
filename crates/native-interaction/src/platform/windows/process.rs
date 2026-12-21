use std::ffi::c_void;
use std::mem::size_of;
use std::ptr::from_ref;

use windows::core::PCWSTR;
use windows::Win32::Foundation::{CloseHandle, HANDLE};
use windows::Win32::System::JobObjects::{
    AssignProcessToJobObject, CreateJobObjectW, JobObjectExtendedLimitInformation,
    SetInformationJobObject, JOBOBJECT_EXTENDED_LIMIT_INFORMATION,
    JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE,
};
use windows::Win32::System::Threading::{OpenProcess, PROCESS_SET_QUOTA, PROCESS_TERMINATE};

/// Owns a Win32 Job Object configured with `JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE`.
///
/// While this guard is alive, the assigned child process tree is bound to Deskflow's lifetime:
/// if Deskflow exits cleanly, panics, aborts, or is terminated via Task Manager, the Windows
/// kernel closes the job handle and immediately terminates the child orchestrator so no orphaned
/// background process remains.
pub struct WindowsChildProcessGuard {
    /// Stored as `isize` so the guard is cleanly `Send + Sync` without raw pointer wrapper traits.
    raw_job_handle: isize,
}

impl WindowsChildProcessGuard {
    pub fn attach(child_pid: u32) -> Result<Self, String> {
        if child_pid == 0 {
            return Err("Cannot attach Job Object to invalid PID 0".to_string());
        }

        // SAFETY: Win32 Job Object and OpenProcess calls are checked for errors and every
        // acquired handle is either owned by `Self` (closed in `Drop`) or closed on error.
        unsafe {
            let job = CreateJobObjectW(None, PCWSTR::null())
                .map_err(|err| format!("CreateJobObjectW failed: {err}"))?;

            let mut limits = JOBOBJECT_EXTENDED_LIMIT_INFORMATION::default();
            limits.BasicLimitInformation.LimitFlags = JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE;

            if let Err(err) = SetInformationJobObject(
                job,
                JobObjectExtendedLimitInformation,
                from_ref(&limits).cast::<c_void>(),
                size_of::<JOBOBJECT_EXTENDED_LIMIT_INFORMATION>() as u32,
            ) {
                let _ = CloseHandle(job);
                return Err(format!("SetInformationJobObject failed: {err}"));
            }

            let process = match OpenProcess(PROCESS_SET_QUOTA | PROCESS_TERMINATE, false, child_pid)
            {
                Ok(handle) => handle,
                Err(err) => {
                    let _ = CloseHandle(job);
                    return Err(format!("OpenProcess({child_pid}) failed: {err}"));
                }
            };

            let assign_result = AssignProcessToJobObject(job, process);
            let _ = CloseHandle(process);

            if let Err(err) = assign_result {
                let _ = CloseHandle(job);
                return Err(format!(
                    "AssignProcessToJobObject({child_pid}) failed: {err}"
                ));
            }

            Ok(Self {
                raw_job_handle: job.0 as isize,
            })
        }
    }
}

impl Drop for WindowsChildProcessGuard {
    fn drop(&mut self) {
        if self.raw_job_handle != 0 {
            // SAFETY: `raw_job_handle` was created by `CreateJobObjectW` and owned exclusively by `Self`.
            unsafe {
                let _ = CloseHandle(HANDLE(self.raw_job_handle as *mut c_void));
            }
            self.raw_job_handle = 0;
        }
    }
}
