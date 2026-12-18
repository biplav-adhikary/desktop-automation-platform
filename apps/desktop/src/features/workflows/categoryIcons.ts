import {
  BarChart3,
  BookOpen,
  Briefcase,
  FileSearch,
  FolderSync,
  HeartPulse,
  type LucideIcon,
  Receipt,
  Repeat,
  Scale,
  Tag,
} from "lucide-react";

const CATEGORY_ICONS: Record<string, LucideIcon> = {
  cleanup: FolderSync,
  documents: FileSearch,
  insights: BarChart3,
  decisions: Scale,
  finance: Receipt,
  routines: Repeat,
  work: Briefcase,
  research: BookOpen,
  health: HeartPulse,
};

export function getCategoryIcon(category: string): LucideIcon {
  return CATEGORY_ICONS[category.trim().toLowerCase()] ?? Tag;
}
