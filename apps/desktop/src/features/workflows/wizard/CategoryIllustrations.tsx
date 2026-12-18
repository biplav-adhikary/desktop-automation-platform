import type { ComponentType } from "react";

export type DecisionCategoryId =
  "SHOPPING" | "TRAVEL" | "HOUSING" | "QUOTES_OFFERS" | "CUSTOM";

export interface DecisionCategoryCardMeta {
  id: DecisionCategoryId;
  title: string;
  subtitle: string;
  examples: string;
  defaultPriorities: string[];
  suggestedPriorities: string[];
}

export const DECISION_CATEGORIES: DecisionCategoryCardMeta[] = [
  {
    id: "SHOPPING",
    title: "Shopping & Purchases",
    subtitle: "Laptops, monitors, gear, appliances & subscriptions",
    examples: "4 browser tabs · Amazon, Best Buy, Apple",
    defaultPriorities: ["Total Price", "Specs & Battery"],
    suggestedPriorities: [
      "Total Price",
      "Specs & Battery",
      "Warranty & Returns",
      "Portability & Weight",
      "Delivery Speed",
      "Long-Term Value",
    ],
  },
  {
    id: "TRAVEL",
    title: "Travel & Stays",
    subtitle: "Flights, hotels, Airbnbs & PDF itineraries",
    examples: "Booking tabs + saved PDF confirmation",
    defaultPriorities: ["Total Cost w/ Fees", "Free Cancellation"],
    suggestedPriorities: [
      "Total Cost w/ Fees",
      "Free Cancellation",
      "Location & Transit",
      "Flight Timing / Layovers",
      "Guest Reviews",
      "Included Amenities",
    ],
  },
  {
    id: "HOUSING",
    title: "Housing & Living",
    subtitle: "Apartments, rentals, utilities & lease PDFs",
    examples: "Rental listings + lease terms document",
    defaultPriorities: ["Monthly Total w/ Fees", "Commute & Neighborhood"],
    suggestedPriorities: [
      "Monthly Total w/ Fees",
      "Commute & Neighborhood",
      "Natural Light & Layout",
      "Lease Flexibility",
      "Pet & Parking Rules",
      "Hidden Move-In Costs",
    ],
  },
  {
    id: "QUOTES_OFFERS",
    title: "Quotes & Offers",
    subtitle: "Insurance, vendor bids, contractors & job offers",
    examples: "2 PDF quotes + comparison web portal",
    defaultPriorities: ["Coverage & Exclusions", "Net Cost"],
    suggestedPriorities: [
      "Coverage & Exclusions",
      "Net Cost",
      "Deductibles & Caps",
      "Contract Lock-In",
      "Support & SLA",
      "Hidden Fees",
    ],
  },
  {
    id: "CUSTOM",
    title: "Custom Decision",
    subtitle: "Compare any open windows, tabs, notes, or documents",
    examples: "Anything you want weighed side by side",
    defaultPriorities: ["Pros & Cons", "Hidden Catch Check"],
    suggestedPriorities: [
      "Pros & Cons",
      "Hidden Catch Check",
      "Cost vs Quality",
      "Missing Details",
      "Quick Recommendation",
    ],
  },
];

function ShoppingIllustration() {
  return (
    <svg
      viewBox="0 0 64 48"
      className="h-11 w-14 shrink-0"
      fill="none"
      aria-hidden="true"
    >
      <rect
        x="4"
        y="8"
        width="24"
        height="32"
        rx="5"
        fill="var(--bg-elevated)"
        stroke="var(--border-strong)"
        strokeWidth="1.5"
      />
      <rect
        x="9"
        y="14"
        width="14"
        height="7"
        rx="2"
        fill="var(--status-info-soft)"
        stroke="var(--status-info-border)"
      />
      <path
        d="M9 27h14M9 32h9"
        stroke="var(--text-muted)"
        strokeWidth="1.7"
        strokeLinecap="round"
      />
      <rect
        x="34"
        y="6"
        width="26"
        height="34"
        rx="5"
        fill="var(--bg-surface)"
        stroke="var(--accent-primary)"
        strokeWidth="1.6"
      />
      <circle cx="47" cy="17" r="5" fill="var(--status-success-soft)" />
      <path
        d="M44.5 17l1.8 1.8 3.4-3.6"
        stroke="var(--status-success)"
        strokeWidth="1.7"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
      <path
        d="M39 28h16M39 33h11"
        stroke="var(--text-secondary)"
        strokeWidth="1.7"
        strokeLinecap="round"
      />
    </svg>
  );
}

function TravelIllustration() {
  return (
    <svg
      viewBox="0 0 64 48"
      className="h-11 w-14 shrink-0"
      fill="none"
      aria-hidden="true"
    >
      <rect
        x="5"
        y="9"
        width="54"
        height="30"
        rx="6"
        fill="var(--bg-elevated)"
        stroke="var(--border-strong)"
        strokeWidth="1.5"
      />
      <path
        d="M14 29c7-9 18-13 32-11"
        stroke="var(--status-info)"
        strokeWidth="1.7"
        strokeDasharray="3 3"
        strokeLinecap="round"
      />
      <circle cx="14" cy="29" r="3" fill="var(--accent-primary)" />
      <circle cx="48" cy="18" r="3.5" fill="var(--status-success)" />
      <path
        d="M16 17h12M36 30h13"
        stroke="var(--text-muted)"
        strokeWidth="1.6"
        strokeLinecap="round"
      />
    </svg>
  );
}

function HousingIllustration() {
  return (
    <svg
      viewBox="0 0 64 48"
      className="h-11 w-14 shrink-0"
      fill="none"
      aria-hidden="true"
    >
      <path
        d="M12 24L32 9l20 15v16a3 3 0 0 1-3 3H15a3 3 0 0 1-3-3V24z"
        fill="var(--bg-elevated)"
        stroke="var(--accent-primary)"
        strokeWidth="1.6"
        strokeLinejoin="round"
      />
      <rect
        x="26"
        y="27"
        width="12"
        height="16"
        rx="2"
        fill="var(--status-violet-soft)"
        stroke="var(--status-violet-border)"
        strokeWidth="1.4"
      />
      <rect
        x="17"
        y="21"
        width="6"
        height="5"
        rx="1"
        fill="var(--status-info-soft)"
      />
      <rect
        x="41"
        y="21"
        width="6"
        height="5"
        rx="1"
        fill="var(--status-info-soft)"
      />
    </svg>
  );
}

function QuotesIllustration() {
  return (
    <svg
      viewBox="0 0 64 48"
      className="h-11 w-14 shrink-0"
      fill="none"
      aria-hidden="true"
    >
      <rect
        x="8"
        y="7"
        width="26"
        height="34"
        rx="4"
        fill="var(--bg-elevated)"
        stroke="var(--border-strong)"
        strokeWidth="1.5"
      />
      <rect
        x="30"
        y="9"
        width="26"
        height="34"
        rx="4"
        fill="var(--bg-surface)"
        stroke="var(--status-success-border)"
        strokeWidth="1.6"
      />
      <path
        d="M14 16h12M14 22h10M36 18h14M36 24h14M36 30h9"
        stroke="var(--text-secondary)"
        strokeWidth="1.6"
        strokeLinecap="round"
      />
      <circle cx="48" cy="35" r="4.5" fill="var(--status-success-soft)" />
      <path
        d="M46 35l1.4 1.4 2.8-2.8"
        stroke="var(--status-success)"
        strokeWidth="1.5"
        strokeLinecap="round"
      />
    </svg>
  );
}

function CustomIllustration() {
  return (
    <svg
      viewBox="0 0 64 48"
      className="h-11 w-14 shrink-0"
      fill="none"
      aria-hidden="true"
    >
      <rect
        x="7"
        y="10"
        width="20"
        height="13"
        rx="3.5"
        fill="var(--status-info-soft)"
        stroke="var(--status-info-border)"
        strokeWidth="1.4"
      />
      <rect
        x="37"
        y="10"
        width="20"
        height="13"
        rx="3.5"
        fill="var(--status-violet-soft)"
        stroke="var(--status-violet-border)"
        strokeWidth="1.4"
      />
      <rect
        x="18"
        y="28"
        width="28"
        height="12"
        rx="4"
        fill="var(--status-success-soft)"
        stroke="var(--status-success-border)"
        strokeWidth="1.4"
      />
      <path
        d="M27 16h10M32 23v5"
        stroke="var(--text-muted)"
        strokeWidth="1.5"
        strokeLinecap="round"
      />
    </svg>
  );
}

const ILLUSTRATIONS: Record<DecisionCategoryId, ComponentType> = {
  SHOPPING: ShoppingIllustration,
  TRAVEL: TravelIllustration,
  HOUSING: HousingIllustration,
  QUOTES_OFFERS: QuotesIllustration,
  CUSTOM: CustomIllustration,
};

export function DecisionCategoryIllustration({
  categoryId,
}: {
  categoryId: DecisionCategoryId;
}) {
  const Graphic = ILLUSTRATIONS[categoryId] ?? CustomIllustration;
  return <Graphic />;
}
