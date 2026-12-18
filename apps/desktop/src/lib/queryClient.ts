import { QueryClient } from "@tanstack/react-query";

export function createAppQueryClient(): QueryClient {
  return new QueryClient({
    defaultOptions: {
      queries: {
        retry: 1,
        staleTime: 10_000,
        refetchOnWindowFocus: false,
      },
      mutations: {
        retry: 0,
      },
    },
  });
}

export const queryKeys = {
  engineStatus: ["engine", "status"] as const,
  observableWindows: ["engine", "windows"] as const,
  diagnostics: ["system", "diagnostics"] as const,
  suggestedFolders: ["system", "suggested-folders"] as const,
  models: {
    all: ["models"] as const,
    catalog: ["models", "catalog"] as const,
    config: ["models", "config"] as const,
    sessionStatus: ["models", "session-status"] as const,
  },
  workflows: {
    all: ["workflows"] as const,
    detail: (workflowId: string) => ["workflows", workflowId] as const,
  },
  executions: {
    all: ["executions"] as const,
    detail: (executionId: string) => ["executions", executionId] as const,
    events: (executionId: string) =>
      ["executions", executionId, "events"] as const,
    journal: (executionId: string) =>
      ["executions", executionId, "journal"] as const,
  },
};
