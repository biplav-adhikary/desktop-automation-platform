import type { ComponentType } from "react";
import type { WorkflowSummary } from "@/api/workflowClient";
import { DefaultWorkflowThumb } from "./DefaultWorkflowThumb";
import { DocumentFinderThumb } from "./DocumentFinderThumb";
import { FolderAuditThumb } from "./FolderAuditThumb";
import { WorkspaceOrganizerThumb } from "./WorkspaceOrganizerThumb";

export interface WorkflowThumbnailProps {
  workflow: WorkflowSummary;
  isHovered: boolean;
}

const CUSTOM_THUMBNAILS: Record<
  string,
  ComponentType<WorkflowThumbnailProps>
> = {
  "workspace-organizer": WorkspaceOrganizerThumb,
  "folder-audit": FolderAuditThumb,
  "document-finder": DocumentFinderThumb,
};

export function WorkflowThumbnail({
  workflow,
  isHovered,
}: WorkflowThumbnailProps) {
  const CustomThumb = CUSTOM_THUMBNAILS[workflow.id];
  if (CustomThumb) {
    return <CustomThumb workflow={workflow} isHovered={isHovered} />;
  }
  return <DefaultWorkflowThumb workflow={workflow} isHovered={isHovered} />;
}
