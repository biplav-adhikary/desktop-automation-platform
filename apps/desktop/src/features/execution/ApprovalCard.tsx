import { ShieldAlert } from "lucide-react";
import { useState } from "react";
import type {
  ApprovalDecisionPayload,
  ExecutionApprovalRecord,
} from "@/api/workflowClient";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { OrganizationPlanPreview } from "./OrganizationPlanPreview";

export interface ApprovalCardProps {
  approval: ExecutionApprovalRecord;
  submitting: boolean;
  onDecide: (payload: ApprovalDecisionPayload) => void | Promise<void>;
}

export function ApprovalCard({
  approval,
  submitting,
  onDecide,
}: ApprovalCardProps) {
  const [note, setNote] = useState("");

  if (approval.impact?.plan) {
    return (
      <OrganizationPlanPreview
        plan={approval.impact.plan}
        submitting={submitting}
        onApprove={onDecide}
        onReject={() =>
          onDecide({ decision: "REJECT", note: "Cancelled by user" })
        }
      />
    );
  }

  return (
    <section className="space-y-4 rounded-2xl border border-[rgba(245,158,11,0.3)] bg-[var(--status-warning-soft)] p-5">
      <div className="flex items-center justify-between gap-2">
        <div className="flex items-center gap-2 text-sm font-semibold text-[var(--text-primary)]">
          <ShieldAlert className="h-4 w-4 text-[var(--status-warning)]" />
          Approval Required
        </div>
        <Badge variant="warning">Pending Decision</Badge>
      </div>

      <p className="text-[13px] leading-relaxed text-[var(--text-secondary)]">
        {approval.prompt}
      </p>

      <Input
        type="text"
        value={note}
        onChange={(event) => setNote(event.target.value)}
        placeholder="Optional decision note…"
      />

      <div className="flex items-center justify-end gap-2">
        <Button
          type="button"
          variant="secondary"
          disabled={submitting}
          onClick={() =>
            void onDecide({
              decision: "REJECT",
              note: note.trim() || undefined,
            })
          }
        >
          Reject
        </Button>
        <Button
          type="button"
          variant="primary"
          disabled={submitting}
          onClick={() =>
            void onDecide({
              decision: "APPROVE",
              note: note.trim() || undefined,
            })
          }
        >
          {submitting ? "Submitting…" : "Approve & Continue"}
        </Button>
      </div>
    </section>
  );
}
