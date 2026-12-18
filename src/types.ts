export type AppScreen =
  | 'home'
  | 'voice'
  | 'chat'
  | 'camera'
  | 'memory'
  | 'productivity'
  | 'planner'
  | 'workspace'
  | 'live'
  | 'settings'
  | 'android';

export type OrbState = 'idle' | 'listening' | 'thinking' | 'speaking' | 'acting';

export type SupportedLanguage = 'Auto' | 'English' | 'Hinglish' | 'Hindi' | 'Urdu' | 'Arabic';

export interface MemoryItem {
  id: string;
  category: string;
  title: string;
  content: string;
  createdAt: string;
  updatedAt: string;
}

export interface AdaptivePreferences {
  preferredLanguage: SupportedLanguage;
  responseLength: 'concise' | 'balanced' | 'detailed';
  responseSpeed?: 'fast' | 'balanced' | 'deep';
  communicationTone: 'natural' | 'casual' | 'formal';
  voiceSpeed: number;
  voiceName: string;
  aiVoicePreset?: 'Zephyr' | 'Kore' | 'Puck' | 'Charon' | 'Fenrir';
  quietHoursEnabled: boolean;
  quietStart: string;
  quietEnd: string;
  proactiveFrequency: 'off' | 'low' | 'balanced';
  backgroundVoiceEnabled: boolean;
}

export interface ReminderItem {
  id: string;
  title: string;
  dueAt: string;
  recurrence: 'none' | 'daily' | 'weekly';
  completed: boolean;
  notified: boolean;
}

export interface ProductivityItem {
  id: string;
  kind: 'note' | 'todo' | 'project' | 'event';
  title: string;
  details?: string;
  dueDate?: string;
  done: boolean;
  createdAt: string;
}

export interface TaskPlan {
  id: string;
  goal: string;
  steps: Array<{ label: string; status: 'pending' | 'running' | 'done' | 'cancelled' }>;
  requiresConfirmation: boolean;
  status: 'ready' | 'running' | 'paused' | 'completed' | 'cancelled';
  createdAt: string;
}

export interface CommunicationDraft {
  id: string;
  channel: 'sms' | 'whatsapp' | 'call';
  recipient: string;
  body: string;
  status: 'pending_confirmation' | 'confirmed' | 'cancelled';
}

export type WorkspaceMutationKind =
  | 'send_email'
  | 'create_calendar_event'
  | 'delete_calendar_event'
  | 'create_google_task'
  | 'create_google_doc'
  | 'create_google_sheet'
  | 'delete_drive_file';

export interface WorkspaceActionDraft {
  id: string;
  action: WorkspaceMutationKind;
  summary: string;
  payload: Record<string, string>;
  status: 'pending_confirmation' | 'confirmed' | 'cancelled';
  resultText?: string;
  errorText?: string;
}

export interface ChatMessage {
  id: string;
  role: 'user' | 'assistant';
  text: string;
  timestamp: string;
  citations?: Array<{ url: string; title?: string }>;
  toolBadges?: string[];
  draft?: CommunicationDraft;
  workspaceDraft?: WorkspaceActionDraft;
  appLaunch?: {
    appName: string;
    searchQuery?: string;
    intentUrl: string;
  };
  planId?: string;
  imagePreview?: string;
  error?: boolean;
}
