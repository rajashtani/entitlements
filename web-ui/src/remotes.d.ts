declare module 'mfeAdmin/MfeAdminRoot' {
  import type { ComponentType } from 'react';

  export interface MfeAdminDecision {
    allowed: boolean;
    missing: string[];
    reason: string;
  }

  export interface MfeAdminProps {
    loginId: string;
    userType?: string;
    functionalUnit?: string;
    externalFirm?: string;
    role?: string;
    region?: string;
    groups?: string[];
    decisions?: Record<string, MfeAdminDecision>;
    authHeaders?: Record<string, string>;
    apiBaseUrl?: string;
  }

  export const MfeAdminRoot: ComponentType<MfeAdminProps>;
}
