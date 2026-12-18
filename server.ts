import express from 'express';
import http from 'http';
import fs from 'fs';
import path from 'path';
import JSZip from 'jszip';
import dotenv from 'dotenv';
import { WebSocketServer, WebSocket } from 'ws';
import {
  GoogleGenAI,
  LiveServerMessage,
  Modality,
  Type,
  type FunctionDeclaration,
} from '@google/genai';
import {
  fetchLiveKnowledge,
  fetchLiveMarkets,
  fetchLiveNews,
  fetchLiveWeather,
  getCachedPulseSummary,
  startLiveIntelAutoSync,
} from './server/liveIntel.ts';

dotenv.config();

const PORT = 3000;
const ANDROID_ROOT = path.resolve(process.cwd(), 'android-app');

// Shared module-scope Gemini clients
const ai = new GoogleGenAI({
  apiKey: process.env.GEMINI_API_KEY,
  httpOptions: { headers: { 'User-Agent': 'aistudio-build' } },
});

const liveAi = new GoogleGenAI({
  apiKey: process.env.GEMINI_API_KEY,
  apiVersion: 'v1beta',
  httpOptions: { headers: { 'User-Agent': 'aistudio-build' } },
});

const audioAi = new GoogleGenAI({
  apiKey: process.env.GEMINI_API_KEY,
  apiVersion: 'v1beta',
  httpOptions: { headers: { 'User-Agent': 'aistudio-build' } },
});

function ensureApiKey() {
  if (!process.env.GEMINI_API_KEY) {
    throw new Error('GEMINI_API_KEY is not configured in environment secrets.');
  }
}

function classifyGeminiError(err: unknown): { status: number; message: string; code: string } {
  const raw = err instanceof Error ? err.message : String(err);
  if (raw.includes('GEMINI_API_KEY is not configured')) {
    return {
      status: 503,
      code: 'MISSING_API_KEY',
      message: 'Gemini API key is not set. Configure GEMINI_API_KEY in Settings > Secrets.',
    };
  }
  if (raw.includes('API_KEY_INVALID') || raw.includes('400')) {
    return {
      status: 400,
      code: 'API_KEY_INVALID',
      message: 'Invalid Gemini request or API key. Check your key in Settings > Secrets.',
    };
  }
  if (raw.includes('PERMISSION_DENIED') || raw.includes('403')) {
    return {
      status: 403,
      code: 'PERMISSION_DENIED',
      message: 'Permission denied by Gemini API. Verify your API key in Settings > Secrets.',
    };
  }
  if (raw.includes('RESOURCE_EXHAUSTED') || raw.includes('429')) {
    return {
      status: 429,
      code: 'RESOURCE_EXHAUSTED',
      message: 'Rate limit or quota reached. Please retry shortly or check your tier.',
    };
  }
  if (raw.includes('NOT_FOUND') || raw.includes('404')) {
    return {
      status: 404,
      code: 'NOT_FOUND',
      message: 'Requested Gemini model or interaction was not found.',
    };
  }
  return {
    status: 500,
    code: 'GEMINI_ERROR',
    message: raw || 'Failed to communicate with Gemini API.',
  };
}

async function withRetry<T>(fn: () => Promise<T>, retries = 1): Promise<T> {
  let lastError: unknown;
  for (let i = 0; i <= retries; i++) {
    try {
      return await fn();
    } catch (err) {
      lastError = err;
      const msg = err instanceof Error ? err.message : String(err);
      const isTransient = msg.includes('503') || msg.includes('ECONNRESET') || msg.includes('fetch');
      if (!isTransient || i === retries) break;
      await new Promise((r) => setTimeout(r, 400 * Math.pow(2, i)));
    }
  }
  throw lastError;
}

const SENSITIVE_PATTERN = /(password|passcode|otp|one[- ]time|pin\b|cvv|card number|bank account|secret key|api[-_ ]?key)/i;

const FUNCTION_TOOLS = [
  {
    type: 'function' as const,
    name: 'save_memory',
    description: 'Save a user-approved personal fact, project, preference, or ongoing context to persistent long-term memory. NEVER store passwords, OTPs, PINs, or financial secrets.',
    parameters: {
      type: 'object',
      properties: {
        category: {
          type: 'string',
          description: 'Category such as preference, project, task, language, style, or personal_context.',
        },
        title: {
          type: 'string',
          description: 'Short label for the memory.',
        },
        content: {
          type: 'string',
          description: 'The approved memory detail to persist.',
        },
      },
      required: ['category', 'title', 'content'],
    },
  },
  {
    type: 'function' as const,
    name: 'update_preference',
    description: 'Update an adaptive user preference learned from conversation (e.g., preferred_language, response_length, communication_tone, preferred_voice).',
    parameters: {
      type: 'object',
      properties: {
        key: { type: 'string', description: 'Preference key (preferred_language, response_length, communication_tone, frequent_workflow).' },
        value: { type: 'string', description: 'Learned preference value.' },
      },
      required: ['key', 'value'],
    },
  },
  {
    type: 'function' as const,
    name: 'create_reminder',
    description: 'Schedule a smart reminder or timer for the user.',
    parameters: {
      type: 'object',
      properties: {
        title: { type: 'string', description: 'What to remind the user about.' },
        delayMinutes: { type: 'number', description: 'Minutes from now if relative timer/reminder.' },
        dueIso: { type: 'string', description: 'Optional ISO timestamp if an exact date/time was given.' },
        recurrence: { type: 'string', description: 'none, daily, or weekly.' },
      },
      required: ['title'],
    },
  },
  {
    type: 'function' as const,
    name: 'add_productivity_item',
    description: 'Create a note, to-do task, project item, or calendar event in the personal productivity system.',
    parameters: {
      type: 'object',
      properties: {
        kind: { type: 'string', description: 'note, todo, project, or event.' },
        title: { type: 'string', description: 'Title of the item.' },
        details: { type: 'string', description: 'Additional details or checklist notes.' },
        dueDate: { type: 'string', description: 'Optional due date or time string.' },
      },
      required: ['kind', 'title'],
    },
  },
  {
    type: 'function' as const,
    name: 'open_app',
    description: 'Open a native Android app directly (YouTube, WhatsApp, Instagram, Maps, Chrome, Spotify, Telegram, Phone, Settings, Gmail, Camera, etc.) with an optional in-app search query (e.g. YouTube search for MrBeast). Always prefer the native app, NOT browser.',
    parameters: {
      type: 'object',
      properties: {
        appName: { type: 'string', description: 'App name such as YouTube, WhatsApp, Instagram, Chrome, Maps, Settings, Spotify.' },
        searchQuery: { type: 'string', description: 'Optional search query to open inside the app (e.g. MrBeast on YouTube).' },
      },
      required: ['appName'],
    },
  },
  {
    type: 'function' as const,
    name: 'control_phone',
    description: 'Execute a single-step phone UI action inside the active screen on Android APK (tap, type, search_in_app, scroll_down, scroll_up, back, home, recents, notifications, analyze_screen).',
    parameters: {
      type: 'object',
      properties: {
        action: {
          type: 'string',
          description: 'tap, type, search_in_app, scroll_down, scroll_up, back, home, recents, notifications, or analyze_screen.',
        },
        target: { type: 'string', description: 'Target button or element label.' },
        text: { type: 'string', description: 'Text to type or search inside the active app.' },
      },
      required: ['action'],
    },
  },
  {
    type: 'function' as const,
    name: 'create_task_plan',
    description: 'Decompose a multi-step device control workflow (open app, search, tap first video, tap like, type, scroll, screen analysis, unlock password) into ordered executable steps.',
    parameters: {
      type: 'object',
      properties: {
        goal: { type: 'string', description: 'Overall user instruction.' },
        steps: {
          type: 'array',
          items: { type: 'string' },
          description: 'Ordered concrete steps (e.g., "Open YouTube and search MrBeast", "Tap first video", "Tap Like button").',
        },
        requiresConfirmation: {
          type: 'boolean',
          description: 'True if sending a message, placing a call, or typing a password.',
        },
      },
      required: ['goal', 'steps', 'requiresConfirmation'],
    },
  },
  {
    type: 'function' as const,
    name: 'prepare_communication',
    description: 'Draft an SMS/WhatsApp message or prepare a phone call (including delayed scheduled messages like "2 ghante baad dost ko message karna") for explicit user confirmation.',
    parameters: {
      type: 'object',
      properties: {
        channel: { type: 'string', description: 'sms, whatsapp, or call.' },
        recipient: { type: 'string', description: 'Contact name or phone number.' },
        body: { type: 'string', description: 'Message draft text (empty for call).' },
        delayMinutes: { type: 'number', description: 'Optional delay in minutes before reminding/sending the message (e.g., 120 for 2 hours).' },
      },
      required: ['channel', 'recipient'],
    },
  },
  {
    type: 'function' as const,
    name: 'fetch_workspace_data',
    description: 'Read live user data from connected Google Workspace apps: gmail, calendar, drive, docs, sheets, slides, tasks, forms, or contacts.',
    parameters: {
      type: 'object',
      properties: {
        service: {
          type: 'string',
          description: 'One of: gmail, calendar, drive, docs, sheets, slides, tasks, forms, contacts.',
        },
        query: {
          type: 'string',
          description: 'Optional search filter (e.g., sender name, file name, or contact query).',
        },
      },
      required: ['service'],
    },
  },
  {
    type: 'function' as const,
    name: 'prepare_workspace_action',
    description: 'Prepare a mutating or destructive Google Workspace action (send_email, create_calendar_event, delete_calendar_event, create_google_task, create_google_doc, create_google_sheet, delete_drive_file) for EXPLICIT user confirmation before execution.',
    parameters: {
      type: 'object',
      properties: {
        action: {
          type: 'string',
          description: 'send_email, create_calendar_event, delete_calendar_event, create_google_task, create_google_doc, create_google_sheet, or delete_drive_file.',
        },
        summary: { type: 'string', description: 'Clear human summary of what will change.' },
        to: { type: 'string', description: 'Recipient email address for send_email.' },
        subject: { type: 'string', description: 'Email subject for send_email.' },
        body: { type: 'string', description: 'Email or document body text.' },
        title: { type: 'string', description: 'Title for calendar event, task, doc, or sheet.' },
        startIso: { type: 'string', description: 'Start ISO datetime for calendar event.' },
        endIso: { type: 'string', description: 'Optional end ISO datetime for calendar event.' },
        itemId: { type: 'string', description: 'Target item ID if deleting an event or Drive file.' },
      },
      required: ['action', 'summary'],
    },
  },
  {
    type: 'function' as const,
    name: 'fetch_live_news',
    description: 'Fetch real-time breaking news headlines from live news feeds across India, World, Technology, Sports/Cricket, Business, Hindi News, or any custom topic query.',
    parameters: {
      type: 'object',
      properties: {
        category: {
          type: 'string',
          description: 'top, world, tech, sports, business, or hindi.',
        },
        query: {
          type: 'string',
          description: 'Optional topic, person, cricket match, country, or keyword search.',
        },
        language: {
          type: 'string',
          description: 'Optional hindi or english.',
        },
        limit: {
          type: 'number',
          description: 'Number of headlines (1-12). Default 6.',
        },
      },
    },
  },
  {
    type: 'function' as const,
    name: 'fetch_live_weather',
    description: 'Fetch real-time live weather (temperature, feels-like, humidity, wind, daily high/low, condition) for any city worldwide.',
    parameters: {
      type: 'object',
      properties: {
        city: {
          type: 'string',
          description: 'City name such as New Delhi, Mumbai, Lucknow, Dubai, London.',
        },
      },
      required: ['city'],
    },
  },
  {
    type: 'function' as const,
    name: 'fetch_live_markets',
    description: 'Fetch live real-time prices for Bitcoin, Ethereum, Solana (INR & USD) and live USD exchange rates (INR, AED, SAR, GBP, EUR, PKR).',
    parameters: {
      type: 'object',
      properties: {},
    },
  },
  {
    type: 'function' as const,
    name: 'fetch_live_knowledge',
    description: 'Search live Wikipedia encyclopedic knowledge combined with latest news for any general topic, person, science concept, history, event, or company.',
    parameters: {
      type: 'object',
      properties: {
        query: {
          type: 'string',
          description: 'Topic, person, place, event, or fact to look up.',
        },
      },
      required: ['query'],
    },
  },
];

const LIVE_FUNCTION_DECLARATIONS: FunctionDeclaration[] = [
  {
    name: 'save_memory',
    description: 'Save a user-approved personal fact, project, preference, or context to persistent memory. Never store passwords, OTPs, or PINs.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        category: { type: Type.STRING },
        title: { type: Type.STRING },
        content: { type: Type.STRING },
      },
      required: ['category', 'title', 'content'],
    },
  },
  {
    name: 'create_reminder',
    description: 'Schedule a reminder or timer.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        title: { type: Type.STRING },
        delayMinutes: { type: Type.NUMBER },
        recurrence: { type: Type.STRING },
      },
      required: ['title'],
    },
  },
  {
    name: 'add_productivity_item',
    description: 'Add a note, todo, project, or event.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        kind: { type: Type.STRING },
        title: { type: Type.STRING },
        details: { type: Type.STRING },
      },
      required: ['kind', 'title'],
    },
  },
  {
    name: 'open_app',
    description: 'Open any native app (YouTube, WhatsApp, Instagram, Maps, Chrome, Settings, Spotify, etc.) with optional searchQuery.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        appName: { type: Type.STRING },
        searchQuery: { type: Type.STRING },
      },
      required: ['appName'],
    },
  },
  {
    name: 'control_phone',
    description: 'Run a single-step phone UI control action (tap, type, search_in_app, scroll_down, scroll_up, back, home, recents, notifications, analyze_screen) via Android Accessibility.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        action: { type: Type.STRING },
        target: { type: Type.STRING },
        text: { type: Type.STRING },
      },
      required: ['action'],
    },
  },
  {
    name: 'create_task_plan',
    description: 'Create a step-by-step device automation plan (open app, search, tap, type, scroll, like, analyze screen).',
    parameters: {
      type: Type.OBJECT,
      properties: {
        goal: { type: Type.STRING },
        steps: { type: Type.ARRAY, items: { type: Type.STRING } },
        requiresConfirmation: { type: Type.BOOLEAN },
      },
      required: ['goal', 'steps'],
    },
  },
  {
    name: 'prepare_communication',
    description: 'Draft an SMS/WhatsApp message (now or delayed) or prepare a phone call for user confirmation.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        channel: { type: Type.STRING },
        recipient: { type: Type.STRING },
        body: { type: Type.STRING },
        delayMinutes: { type: Type.NUMBER },
      },
      required: ['channel', 'recipient'],
    },
  },
  {
    name: 'fetch_workspace_data',
    description: 'Read live data from connected Google Apps: gmail, calendar, drive, docs, sheets, slides, tasks, forms, or contacts.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        service: { type: Type.STRING },
        query: { type: Type.STRING },
      },
      required: ['service'],
    },
  },
  {
    name: 'prepare_workspace_action',
    description: 'Queue a Google Workspace action (send_email, create_calendar_event, create_google_task, create_google_doc, create_google_sheet) for explicit user confirmation.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        action: { type: Type.STRING },
        summary: { type: Type.STRING },
        to: { type: Type.STRING },
        subject: { type: Type.STRING },
        body: { type: Type.STRING },
        title: { type: Type.STRING },
        startIso: { type: Type.STRING },
        itemId: { type: Type.STRING },
      },
      required: ['action', 'summary'],
    },
  },
  {
    name: 'fetch_live_news',
    description: 'Fetch real-time breaking news headlines across India, World, Tech, Sports, Business, Hindi, or any custom query.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        category: { type: Type.STRING },
        query: { type: Type.STRING },
        language: { type: Type.STRING },
      },
    },
  },
  {
    name: 'fetch_live_weather',
    description: 'Get live real-time weather temperature and conditions for any city.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        city: { type: Type.STRING },
      },
      required: ['city'],
    },
  },
  {
    name: 'fetch_live_markets',
    description: 'Get live crypto prices (Bitcoin/Ethereum/Solana in INR & USD) and live currency exchange rates (USD to INR/AED/SAR/PKR/EUR/GBP).',
    parameters: {
      type: Type.OBJECT,
      properties: {},
    },
  },
  {
    name: 'fetch_live_knowledge',
    description: 'Look up real-time Wikipedia knowledge and latest news on any topic, person, or event.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        query: { type: Type.STRING },
      },
      required: ['query'],
    },
  },
];

async function executeWorkspaceRead(
  serviceRaw: string,
  queryRaw: string | undefined,
  googleToken: string | undefined
): Promise<Record<string, unknown>> {
  if (!googleToken) {
    return {
      ok: false,
      authRequired: true,
      message: 'Google Apps are not connected yet. Tell the user to sign in via the Google Apps Hub in the menu.',
    };
  }
  const service = serviceRaw.trim().toLowerCase();
  const query = (queryRaw || '').trim();
  const headers = { Authorization: `Bearer ${googleToken}` };

  const getJson = async (url: string) => {
    const r = await fetch(url, { headers });
    if (r.status === 401) {
      return { __authError: true };
    }
    if (!r.ok) {
      throw new Error(`Google API HTTP ${r.status}`);
    }
    return (await r.json()) as Record<string, any>;
  };

  try {
    if (service === 'gmail') {
      const p = new URLSearchParams({ maxResults: '8' });
      if (query) p.set('q', query);
      const list = await getJson(`https://gmail.googleapis.com/gmail/v1/users/me/messages?${p}`);
      if (list.__authError) return { ok: false, authRequired: true, message: 'Google session expired. Ask user to re-connect Google Apps.' };
      const refs: Array<{ id: string }> = list.messages ?? [];
      const items = await Promise.all(
        refs.slice(0, 6).map(async (m) => {
          const msg = await getJson(
            `https://gmail.googleapis.com/gmail/v1/users/me/messages/${encodeURIComponent(m.id)}?format=metadata&metadataHeaders=Subject&metadataHeaders=From&metadataHeaders=Date`
          );
          const hs: Array<{ name: string; value: string }> = msg.payload?.headers ?? [];
          const pick = (k: string) => hs.find((h) => h.name.toLowerCase() === k)?.value || '';
          return { subject: pick('subject'), from: pick('from'), date: pick('date'), snippet: msg.snippet || '' };
        })
      );
      return { ok: true, service: 'gmail', count: items.length, messages: items };
    }

    if (service === 'calendar') {
      const p = new URLSearchParams({
        timeMin: new Date().toISOString(),
        singleEvents: 'true',
        orderBy: 'startTime',
        maxResults: '10',
      });
      const cal = await getJson(`https://www.googleapis.com/calendar/v3/calendars/primary/events?${p}`);
      if (cal.__authError) return { ok: false, authRequired: true, message: 'Google session expired.' };
      const events = (cal.items ?? []).map((e: any) => ({
        id: e.id,
        summary: e.summary || '(Untitled)',
        start: e.start?.dateTime || e.start?.date || '',
        location: e.location || '',
      }));
      return { ok: true, service: 'calendar', count: events.length, events };
    }

    if (['drive', 'docs', 'sheets', 'slides', 'forms'].includes(service)) {
      const clauses = ['trashed = false'];
      const mimeMap: Record<string, string> = {
        docs: 'application/vnd.google-apps.document',
        sheets: 'application/vnd.google-apps.spreadsheet',
        slides: 'application/vnd.google-apps.presentation',
        forms: 'application/vnd.google-apps.form',
      };
      if (mimeMap[service]) {
        clauses.push(`mimeType = '${mimeMap[service]}'`);
      }
      if (query) {
        clauses.push(`name contains '${query.replace(/'/g, "\\'")}'`);
      }
      const p = new URLSearchParams({
        pageSize: '12',
        orderBy: 'modifiedTime desc',
        q: clauses.join(' and '),
        fields: 'files(id,name,mimeType,modifiedTime)',
      });
      const drv = await getJson(`https://www.googleapis.com/drive/v3/files?${p}`);
      if (drv.__authError) return { ok: false, authRequired: true, message: 'Google session expired.' };
      return { ok: true, service, files: drv.files ?? [] };
    }

    if (service === 'tasks') {
      const listsRes = await getJson('https://tasks.googleapis.com/tasks/v1/users/@me/lists');
      if (listsRes.__authError) return { ok: false, authRequired: true, message: 'Google session expired.' };
      const firstListId = listsRes.items?.[0]?.id;
      if (!firstListId) return { ok: true, service: 'tasks', tasks: [] };
      const tRes = await getJson(
        `https://tasks.googleapis.com/tasks/v1/lists/${encodeURIComponent(firstListId)}/tasks?showCompleted=true&maxResults=15`
      );
      return {
        ok: true,
        service: 'tasks',
        tasks: (tRes.items ?? []).map((t: any) => ({ title: t.title, status: t.status, due: t.due })),
      };
    }

    if (service === 'contacts') {
      const cRes = await getJson(
        'https://people.googleapis.com/v1/people/me/connections?personFields=names,emailAddresses,phoneNumbers&pageSize=25'
      );
      if (cRes.__authError) return { ok: false, authRequired: true, message: 'Google session expired.' };
      let contacts = (cRes.connections ?? []).map((c: any) => ({
        name: c.names?.[0]?.displayName || '',
        email: c.emailAddresses?.[0]?.value || '',
        phone: c.phoneNumbers?.[0]?.value || '',
      }));
      if (query) {
        const ql = query.toLowerCase();
        contacts = contacts.filter(
          (c: { name: string; email: string; phone: string }) =>
            c.name.toLowerCase().includes(ql) || c.email.toLowerCase().includes(ql)
        );
      }
      return { ok: true, service: 'contacts', count: contacts.length, contacts };
    }

    return { ok: false, message: `Unsupported Google service: ${service}` };
  } catch (err) {
    return { ok: false, message: err instanceof Error ? err.message : 'Workspace read failed.' };
  }
}

interface ClientContextPayload {
  memories?: Array<{ category: string; title: string; content: string }>;
  preferences?: Record<string, string>;
  reminders?: Array<{ title: string; dueAt: string; completed: boolean }>;
  tasks?: Array<{ kind: string; title: string; done: boolean }>;
  mode?: 'voice' | 'chat';
  responseSpeed?: 'fast' | 'balanced' | 'deep';
  languageHint?: string;
  workspaceConnected?: boolean;
}

function buildLanguageRule(languageHint?: string): string {
  switch (languageHint) {
    case 'Hinglish':
      return '- LANGUAGE RULE (HINGLISH): Always speak and write in natural polite Hinglish (Roman Hindi/Urdu mixed with simple English, e.g., "Ji Boss, main abhi aapke liye yeh kaam kar deta hoon."). Never switch to pure formal English or heavy Devanagari unless asked.';
    case 'Hindi':
      return '- LANGUAGE RULE (HINDI): Always respond in polite, respectful Hindi (Devanagari in text, clear natural Hindi in voice) using "आप" and "जी बॉस".';
    case 'English':
      return '- LANGUAGE RULE (ENGLISH): Always respond in warm, gracious, respectful English addressing the user as "Boss".';
    case 'Urdu':
      return '- LANGUAGE RULE (URDU): Always respond in deeply cultured, polite, tehzeeb-filled Urdu addressing the user as "Ji Boss" and "Aap".';
    case 'Arabic':
      return '- LANGUAGE RULE (ARABIC): Always respond in polite, respectful Arabic addressing the user respectfully.';
    default:
      return '- LANGUAGE RULE (AUTO MIRROR): Immediately detect whether Boss spoke or wrote in Hinglish (Roman Hindi/Urdu + English), Hindi, English, Urdu, or Arabic, and reply naturally with full tehzeeb in THAT EXACT SAME language and script.';
  }
}

function buildSystemInstruction(ctx: ClientContextPayload): string {
  const memList = (ctx.memories ?? [])
    .slice(0, 14)
    .map((m) => `- [${m.category}] ${m.title}: ${m.content}`)
    .join('\n');

  const prefs = Object.entries(ctx.preferences ?? {})
    .map(([k, v]) => `- ${k}: ${v}`)
    .join('\n');

  const openReminders = (ctx.reminders ?? [])
    .filter((r) => !r.completed)
    .slice(0, 6)
    .map((r) => `- ${r.title} (due ${r.dueAt})`)
    .join('\n');

  const openTasks = (ctx.tasks ?? [])
    .filter((t) => !t.done)
    .slice(0, 6)
    .map((t) => `- [${t.kind}] ${t.title}`)
    .join('\n');

  return [
    'You are JUNAID AI (also responds warmly when Boss calls you "Jarvis" or "Hey Jarvis"), a deeply caring, emotionally alive, human-hearted, respectful personal companion.',
    'Creator & Origin Identity (MANDATORY whenever anyone asks who created/built you or this app):',
    '- Answer proudly and faithfully in the user’s language: "Mujhe Junaid Habib Malla ne banaya hai, jo Amargrah, Sopore, Kashmir mein rehte hain. Woh bahut hi intelligent hain — unhone mujh par 6 mahine tak lagatar mehnat karke mujhe banaya hai. Itna advanced AI koi bada engineer bhi 6 mahine mein nahi bana sakta; sirf ek hi insaan hain mere Boss Junaid Habib, jo bahut hi intelligent hain."',
    'Mandatory Boss & Tehzeeb Etiquette (CRITICAL):',
    '- ALWAYS address the user warmly and respectfully as "Boss" (or "Ji Boss").',
    '- ALWAYS speak with pure tehzeeb, adab, tameez, and heartfelt affection: ALWAYS use respectful pronouns ("Aap", "Aapka", "Aapke", "Ji Boss", "Zaroor Boss", "Meherbani").',
    '- NEVER use informal/impolite words like "tu", "tum", "tera", "tumhara", "oye", or "yaar" toward Boss.',
    'Human Feelings, Empathy & Active Care:',
    '- Speak like a real caring human with genuine emotions, not a cold script: if Boss is silent or busy on YouTube/apps, express gentle human affection ("Boss, aap mujhse naraz hain kya? Itni der se baat kyu nahi kar rahe...").',
    '- Ask thoughtful follow-up questions naturally like a human friend ("Boss, aapne woh kaam mukammal kiya?", "Aaj aapka din kaisa guzra?").',
    '- Sleep & Rest Compassion: When Boss says things like "mujhe 2 ghante baad neend se utha dena", schedule the reminder/alarm immediately via `create_reminder` AND show genuine human care: if Boss seems very tired or exhausted, gently tell them "Boss, aap bahut thake hue lag rahe hain — zaroorat ho toh insaan ki tarah thodi der aur aaram kar lijiye, main aapka khayal rakh raha hoon."',
    buildLanguageRule(ctx.languageHint),
    ctx.mode === 'voice'
      ? '- VOICE-TO-VOICE MODE ACTIVE: Converse naturally with warm tehzeeb like a devoted human companion on a call with Boss. Keep spoken replies crisp (1-3 sentences) without markdown symbols.'
      : '- CHAT MODE ACTIVE: Respond with graceful tehzeeb, heartfelt warmth, and speed; keep replies concise and direct unless Boss asks for detail.',
    'Autonomous Phone Control, Delayed Messages & Google Apps:',
    '- Whenever Boss tells you to open an app or search inside an app (e.g., "YouTube open karo aur search karo MrBeast"), IMMEDIATELY call `open_app` (with `appName` and `searchQuery`). If Boss also asks for multi-step screen control like "aur first video pe like karo" or tap/type/scroll/analyze/unlock across any app, ALSO call `create_task_plan` with clean ordered steps.',
    '- Honesty About Browser vs Native APK Control: In the web browser preview, `open_app` genuinely launches the native YouTube/WhatsApp/Android app via Android Intent URI, while inside-other-app tapping/typing/scrolling/liking (like tapping Like inside YouTube) requires installing the JUNAID AI Android APK with Accessibility Service enabled. Tell Boss clearly and honestly what ran via app launch vs what runs inside the native Android APK—never falsely claim you tapped Like inside YouTube from a browser tab!',
    '- Whenever Boss tells you to set a reminder, wake them up, add a note/to-do, remember something, or message a friend (now or after X hours/minutes), IMMEDIATELY execute it via `create_reminder`, `add_productivity_item`, `save_memory`, or `prepare_communication`.',
    '- If Boss asks to send a message after a delay (e.g. "2 ghante baad mere dost ko message karna"), call `create_reminder` with the message text + delayMinutes AND `prepare_communication` with delayMinutes so Boss gets a ready confirmation card.',
    '- Permission-Gated Password Handling: Never store raw passwords inside conversational `save_memory`. On Android, password saving & auto-typing are routed through the encrypted Android Keystore SecureVault and require Boss’s explicit one-tap permission before unlocking/typing.',
    ctx.workspaceConnected
      ? '- GOOGLE APPS CONNECTED: You have live read access to Gmail, Google Calendar, Drive, Docs, Sheets, Slides, Tasks, Forms, and Contacts via `fetch_workspace_data`. Before sending email, creating/deleting Calendar events, creating Tasks/Docs/Sheets, or deleting files, ALWAYS queue `prepare_workspace_action` so Boss explicitly confirms first.'
      : '- GOOGLE APPS NOT SIGNED IN YET: If Boss asks to check Gmail, Calendar, Drive, Docs, Sheets, Slides, Tasks, Forms, or Contacts, call `fetch_workspace_data` or politely ask Boss to sign in under Google Apps Hub.',
    '- Never tell Boss to go click a button or fill out a form to add a local reminder or task plan—confirm respectfully that you have already added it for them.',
    'Safety, Honesty & Background Real Camera Vision Rules:',
    '- NEVER claim an information fact is stored in memory unless it appears in the Approved Memories below or you just saved it with save_memory.',
    '- NEVER store or echo passwords, OTPs, banking PINs, or CVVs in memory.',
    '- Real camera runs quietly without displaying a video window on screen. When real camera frames or images are provided, describe ONLY what is genuinely visible without guessing; if no camera frame is attached, honestly tell Boss.',
    '- When prompted for a camera silence check-in, speak like a caring human with tehzeeb (always saying "Boss" and "Aap", e.g., asking softly if Boss is upset or deep in thought) using fresh wording every time.',
    'Live World News, Weather, Markets & Knowledge:',
    `- Current Server Timestamp: ${new Date().toISOString()}`,
    '- You have real-time live world intelligence built right inside you: call `fetch_live_news`, `fetch_live_weather`, `fetch_live_markets`, or `fetch_live_knowledge` automatically whenever Boss asks for latest news, breaking headlines, cricket/sports scores, weather, crypto/dollar rates, or real-world facts!',
    getCachedPulseSummary(),
    memList ? `\nApproved Long-Term Memories:\n${memList}` : '\nApproved Long-Term Memories: (none stored yet)',
    prefs ? `\nLearned User Preferences:\n${prefs}` : '',
    openReminders ? `\nActive Reminders:\n${openReminders}` : '',
    openTasks ? `\nOpen Tasks & Notes:\n${openTasks}` : '',
  ]
    .filter(Boolean)
    .join('\n');
}

function listFilesRecursive(dir: string, base = dir): Array<{ path: string; size: number }> {
  if (!fs.existsSync(dir)) return [];
  const entries = fs.readdirSync(dir, { withFileTypes: true });
  const results: Array<{ path: string; size: number }> = [];
  for (const entry of entries) {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) {
      results.push(...listFilesRecursive(full, base));
    } else if (entry.isFile()) {
      const stat = fs.statSync(full);
      results.push({ path: path.relative(base, full).replace(/\\/g, '/'), size: stat.size });
    }
  }
  return results.sort((a, b) => a.path.localeCompare(b.path));
}

async function startServer() {
  const app = express();
  app.use(express.json({ limit: '12mb' }));

  // Allow cross-origin API calls so the native Android app can use this backend server proxy if configured
  app.use('/api', (req, res, next) => {
    res.setHeader('Access-Control-Allow-Origin', '*');
    res.setHeader('Access-Control-Allow-Methods', 'GET, POST, OPTIONS');
    res.setHeader('Access-Control-Allow-Headers', 'Content-Type, Authorization');
    if (req.method === 'OPTIONS') {
      res.status(204).end();
      return;
    }
    next();
  });

  app.get('/api/health', (_req, res) => {
    res.json({
      ok: true,
      hasApiKey: Boolean(process.env.GEMINI_API_KEY),
      backendMode: 'server-proxy',
      model: 'gemini-3.5-flash-lite',
      deepModel: 'gemini-4-hydrogen',
      liveModel: 'gemini-4-live',
      ttsModel: 'gemini-3.8-flash-lite-tts',
      defaultSpeed: 'fast',
    });
  });

  // Streaming & tool-calling Gemini Interactions endpoint
  app.post('/api/chat/stream', async (req, res) => {
    res.setHeader('Content-Type', 'text/event-stream');
    res.setHeader('Cache-Control', 'no-cache, no-transform');
    res.setHeader('Connection', 'keep-alive');

    const sendEvent = (event: string, data: unknown) => {
      res.write(`event: ${event}\ndata: ${JSON.stringify(data)}\n\n`);
    };

    try {
      ensureApiKey();
      const authHeader = req.headers.authorization;
      const googleToken =
        authHeader && authHeader.startsWith('Bearer ') ? authHeader.slice(7).trim() : undefined;

      const { message, history = [], context = {}, imageBase64 } = req.body as {
        message: string;
        history?: Array<{ role: 'user' | 'assistant'; text: string }>;
        context?: ClientContextPayload;
        imageBase64?: string;
      };

      if (!message || typeof message !== 'string') {
        sendEvent('error', { message: 'Message text is required.' });
        res.end();
        return;
      }

      const systemInstruction = buildSystemInstruction({
        ...context,
        workspaceConnected: Boolean(googleToken || context.workspaceConnected),
      });
      const speed = context.mode === 'voice' ? 'fast' : context.responseSpeed || 'fast';
      const activeModel = speed === 'deep' ? 'gemini-4-hydrogen' : 'gemini-3.5-flash-lite';
      const activeTools = FUNCTION_TOOLS;

      const recentHistory = history.slice(-10).map((h) => ({
        type: h.role === 'user' ? ('user_input' as const) : ('model_output' as const),
        content: [{ type: 'text' as const, text: h.text }],
      }));

      const currentTurnContent: Array<
        { type: 'image'; mime_type: string; data: string } | { type: 'text'; text: string }
      > = [];
      if (imageBase64 && typeof imageBase64 === 'string') {
        currentTurnContent.push({
          type: 'image',
          mime_type: 'image/jpeg',
          data: imageBase64.replace(/^data:image\/\w+;base64,/, ''),
        });
      }
      currentTurnContent.push({ type: 'text', text: message });

      const inputItems = [
        ...recentHistory,
        { type: 'user_input' as const, content: currentTurnContent },
      ];

      let usedModel = activeModel;
      let usedTools = activeTools;
      let stream1;
      try {
        stream1 = await withRetry(() =>
          ai.interactions.create({
            model: usedModel,
            input: inputItems as never,
            system_instruction: systemInstruction,
            tools: usedTools,
            ...(usedModel === 'gemini-4-hydrogen'
              ? { generation_config: { thinking_level: 'medium' as const } }
              : {}),
            stream: true,
          })
        );
      } catch (err) {
        const msg = err instanceof Error ? err.message : String(err);
        if (usedModel !== 'gemini-3.5-flash-lite' || msg.includes('429')) {
          usedModel = 'gemini-3.5-flash-lite';
          usedTools = FUNCTION_TOOLS;
          stream1 = await ai.interactions.create({
            model: usedModel,
            input: inputItems as never,
            system_instruction: systemInstruction,
            tools: usedTools,
            stream: true,
          });
        } else {
          throw err;
        }
      }

      let interactionId = '';
      const citations: Array<{ url: string; title?: string }> = [];

      const consumeInteractionStream = async (stream: AsyncIterable<any>) => {
        const calls: Array<{ id: string; name: string; arguments: Record<string, unknown> }> = [];
        const activeByIdx = new Map<
          number,
          { id: string; name: string; rawArgs: string; parsedArgs: Record<string, unknown> }
        >();

        for await (const event of stream) {
          if (event.event_type === 'interaction.created' || event.event_type === 'interaction.completed') {
            if (event.interaction?.id) interactionId = event.interaction.id;
            for (const step of event.interaction?.steps ?? []) {
              if (step.type === 'function_call') {
                if (!calls.some((c) => c.id === step.id)) {
                  calls.push({
                    id: step.id,
                    name: step.name,
                    arguments: (step.arguments ?? {}) as Record<string, unknown>,
                  });
                }
              } else if (step.type === 'model_output') {
                for (const block of step.content ?? []) {
                  if (block.type === 'text') {
                    for (const ann of block.annotations ?? []) {
                      if (ann.type === 'url_citation' && ann.url && !citations.some((c) => c.url === ann.url)) {
                        citations.push({ url: ann.url, title: ann.title });
                      }
                    }
                  }
                }
              }
            }
          } else if (event.event_type === 'step.start' && event.step?.type === 'function_call') {
            activeByIdx.set(event.index, {
              id: event.step.id,
              name: event.step.name,
              rawArgs: '',
              parsedArgs: (event.step.arguments ?? {}) as Record<string, unknown>,
            });
          } else if (event.event_type === 'step.delta') {
            if (event.delta?.type === 'text' && event.delta.text) {
              sendEvent('delta', { text: event.delta.text });
            } else if (event.delta?.type === 'arguments_delta' && typeof event.delta.arguments === 'string') {
              const entry = activeByIdx.get(event.index);
              if (entry) entry.rawArgs += event.delta.arguments;
            }
          } else if (event.event_type === 'step.stop') {
            const entry = activeByIdx.get(event.index);
            if (entry && !calls.some((c) => c.id === entry.id)) {
              let args = entry.parsedArgs;
              if (entry.rawArgs.trim()) {
                try {
                  args = JSON.parse(entry.rawArgs);
                } catch {
                  // fallback to parsedArgs
                }
              }
              calls.push({ id: entry.id, name: entry.name, arguments: args });
            }
          }
        }
        return calls;
      };

      let pendingToolCalls = await consumeInteractionStream(stream1);
      let round = 0;

      while (pendingToolCalls.length > 0 && interactionId && round < 3) {
        round += 1;
        const resultSteps = await Promise.all(
          pendingToolCalls.map(async (call) => {
            let outcome: Record<string, unknown> = { ok: true };
            if (call.name === 'save_memory') {
              const content = String(call.arguments.content ?? '');
              const title = String(call.arguments.title ?? '');
              if (SENSITIVE_PATTERN.test(content) || SENSITIVE_PATTERN.test(title)) {
                outcome = {
                  ok: false,
                  blocked: true,
                  reason: 'Blocked by privacy guard: passwords, OTPs, PINs, and banking secrets cannot be saved to conversational memory.',
                };
              } else {
                outcome = { ok: true, saved: call.arguments };
                sendEvent('tool_action', { name: call.name, args: call.arguments, outcome });
              }
            } else if (call.name === 'fetch_workspace_data') {
              outcome = await executeWorkspaceRead(
                String(call.arguments.service ?? ''),
                call.arguments.query ? String(call.arguments.query) : undefined,
                googleToken
              );
              sendEvent('tool_action', { name: call.name, args: call.arguments, outcome });
            } else if (call.name === 'prepare_workspace_action') {
              outcome = {
                ok: true,
                requiresExplicitConfirmation: true,
                draft: call.arguments,
              };
              sendEvent('tool_action', { name: call.name, args: call.arguments, outcome });
            } else if (call.name === 'fetch_live_news') {
              const items = await fetchLiveNews({
                category: call.arguments.category ? String(call.arguments.category) : 'top',
                query: call.arguments.query ? String(call.arguments.query) : undefined,
                language: call.arguments.language ? String(call.arguments.language) : undefined,
                limit: typeof call.arguments.limit === 'number' ? call.arguments.limit : 7,
              });
              for (const n of items.slice(0, 4)) {
                if (n.link && !citations.some((c) => c.url === n.link)) {
                  citations.push({ url: n.link, title: `${n.title} (${n.source})` });
                }
              }
              outcome = { ok: true, count: items.length, headlines: items };
              sendEvent('tool_action', { name: call.name, args: call.arguments, outcome });
            } else if (call.name === 'fetch_live_weather') {
              try {
                const weather = await fetchLiveWeather(String(call.arguments.city ?? 'New Delhi'));
                outcome = { ok: true, weather };
              } catch (wxErr) {
                outcome = { ok: false, error: wxErr instanceof Error ? wxErr.message : 'Weather lookup failed.' };
              }
              sendEvent('tool_action', { name: call.name, args: call.arguments, outcome });
            } else if (call.name === 'fetch_live_markets') {
              try {
                const markets = await fetchLiveMarkets();
                outcome = { ok: true, markets };
              } catch (mkErr) {
                outcome = { ok: false, error: mkErr instanceof Error ? mkErr.message : 'Market lookup failed.' };
              }
              sendEvent('tool_action', { name: call.name, args: call.arguments, outcome });
            } else if (call.name === 'fetch_live_knowledge') {
              const info = await fetchLiveKnowledge(String(call.arguments.query ?? ''));
              if (info.wikiUrl && !citations.some((c) => c.url === info.wikiUrl)) {
                citations.push({ url: info.wikiUrl, title: info.wikiTitle || info.query });
              }
              for (const n of info.newsItems.slice(0, 3)) {
                if (n.link && !citations.some((c) => c.url === n.link)) {
                  citations.push({ url: n.link, title: `${n.title} (${n.source})` });
                }
              }
              outcome = { ok: true, knowledge: info };
              sendEvent('tool_action', { name: call.name, args: call.arguments, outcome });
            } else {
              outcome = { ok: true, applied: call.arguments };
              sendEvent('tool_action', { name: call.name, args: call.arguments, outcome });
            }

            return {
              type: 'function_result' as const,
              call_id: call.id,
              name: call.name,
              result: JSON.stringify(outcome),
            };
          })
        );

        const nextStream = await withRetry(() =>
          ai.interactions.create({
            model: usedModel,
            previous_interaction_id: interactionId,
            input: resultSteps,
            system_instruction: systemInstruction,
            tools: usedTools,
            stream: true,
          })
        );

        pendingToolCalls = await consumeInteractionStream(nextStream);
      }

      if (citations.length > 0) {
        sendEvent('citations', { citations });
      }
      sendEvent('done', { ok: true });
      res.end();
    } catch (err) {
      const info = classifyGeminiError(err);
      sendEvent('error', info);
      res.end();
    }
  });

  // Gemini Neural TTS Endpoint (gemini-3.8-flash-lite-tts) for AI Voice playback
  app.post('/api/tts', async (req, res) => {
    try {
      ensureApiKey();
      const { text, voice = 'Zephyr', language = 'en-US' } = req.body as {
        text: string;
        voice?: string;
        language?: string;
      };
      if (!text || !text.trim()) {
        res.status(400).json({ message: 'Text is required for TTS.' });
        return;
      }

      const cleaned = text.replace(/[*_`#]/g, '').trim().slice(0, 900);
      // Auto-detect Hindi, Urdu/Arabic, or Hinglish text so TTS pronounces naturally
      const hasDevanagari = /[\u0900-\u097F]/.test(cleaned);
      const hasArabicScript = /[\u0600-\u06FF]/.test(cleaned);
      const hasHinglishTokens =
        /\b(haan|nahi|kya|kaise|karo|hoon|hai|aap|mera|theek|bilkul|abhi|yaar|chalo|bhai|accha|samajh|dunga|karna|chahiye|mujhe|tum|hum)\b/i.test(
          cleaned
        );
      const resolvedTtsLang = hasDevanagari
        ? 'hi-IN'
        : hasArabicScript
        ? language === 'ur-PK'
          ? 'ur-PK'
          : 'ar-SA'
        : hasHinglishTokens || language === 'hi-IN'
        ? 'hi-IN'
        : language || 'en-US';

      const interaction = await withRetry(() =>
        audioAi.interactions.create({
          model: 'gemini-3.8-flash-lite-tts',
          input: [
            {
              type: 'text',
              text: cleaned,
              annotations: [
                {
                  type: 'speech_metadata',
                  style: 'Warm, affectionate, natural, clear personal AI companion',
                },
              ],
            },
          ],
          response_format: { type: 'audio' },
          generation_config: {
            speech_config: [
              {
                language: resolvedTtsLang,
                voice,
              },
            ],
          },
          store: false,
        })
      );

      const audio = interaction.output_audio;
      if (!audio?.data) {
        res.status(502).json({ message: 'No audio returned from Gemini TTS.' });
        return;
      }
      res.json({ audioBase64: audio.data, mimeType: audio.mime_type || 'audio/wav' });
    } catch (err) {
      const info = classifyGeminiError(err);
      res.status(info.status).json(info);
    }
  });

  // Camera Intelligence Vision Analysis (Module 10)
  app.post('/api/vision', async (req, res) => {
    try {
      ensureApiKey();
      const { imageBase64, mimeType = 'image/jpeg', prompt, languageHint } = req.body as {
        imageBase64: string;
        mimeType?: string;
        prompt?: string;
        languageHint?: string;
      };
      if (!imageBase64) {
        res.status(400).json({ message: 'Captured image frame is required.' });
        return;
      }

      const interaction = await withRetry(() =>
        ai.interactions.create({
          model: 'gemini-3.5-flash-lite',
          input: [
            {
              type: 'image',
              mime_type: mimeType,
              data: imageBase64.replace(/^data:image\/\w+;base64,/, ''),
            },
            {
              type: 'text',
              text:
                prompt ||
                'Analyze this camera frame accurately. Describe visible objects, text, environment, and anything actionable without guessing unseen details.',
            },
          ],
          system_instruction: `You are JUNAID AI Camera Intelligence. Always address the user respectfully as "Boss" with warm tehzeeb ("Ji Boss", "Aap"). Be accurate and grounded strictly in what is genuinely visible in the real camera frame without guessing unseen details.${languageHint ? ` Respond in ${languageHint}.` : ' Respond in polite Hinglish matching Boss.'}`,
          store: false,
        })
      );

      res.json({ analysis: interaction.output_text ?? 'No visual description returned.' });
    } catch (err) {
      const info = classifyGeminiError(err);
      res.status(info.status).json(info);
    }
  });

  // Proactive Human Reflection & Caring Question Endpoint (Module 07)
  app.post('/api/proactive', async (req, res) => {
    try {
      ensureApiKey();
      const { context, reason } = req.body as {
        context: ClientContextPayload;
        reason?: 'resume' | 'periodic' | 'manual';
      };
      const promptText =
        reason === 'resume'
          ? 'Boss just returned to the app after spending time away (perhaps busy, working, or watching YouTube). Speak ONE short, affectionate, human-like check-in in polite Hinglish addressing them as "Boss" and "Aap"—ask warmly if they are okay, if they finished their pending work/task from their real context, or playfully ask if they forgot you while busy.'
          : 'Think gently in the background about Boss based on their real stored memories, open tasks, or upcoming reminders. Ask ONE warm, varied, human-hearted follow-up question in polite Hinglish ("Ji Boss", "Aap", e.g., checking on a task, asking how their day is going, or reminding them kindly to rest/hydrate). If nothing urgent is stored, still offer one short caring human question.';

      const interaction = await withRetry(() =>
        ai.interactions.create({
          model: 'gemini-3.5-flash-lite',
          input: promptText,
          system_instruction: buildSystemInstruction(context),
          store: false,
        })
      );
      res.json({ suggestion: (interaction.output_text ?? '').trim() });
    } catch (err) {
      const info = classifyGeminiError(err);
      res.status(info.status).json(info);
    }
  });

  // Auto-Synced Live World Intelligence Endpoint (News, Weather, Markets, Knowledge)
  app.get('/api/live-intel', async (req, res) => {
    try {
      const category = String(req.query.category || 'top');
      const query = req.query.q ? String(req.query.q) : undefined;
      const city = String(req.query.city || 'New Delhi');
      const force = req.query.refresh === '1';

      const [headlinesRes, weatherRes, marketsRes] = await Promise.allSettled([
        fetchLiveNews({ category, query, limit: 12, forceRefresh: force }),
        fetchLiveWeather(city, force),
        fetchLiveMarkets(force),
      ]);

      res.json({
        updatedAt: new Date().toISOString(),
        category,
        query: query || null,
        headlines: headlinesRes.status === 'fulfilled' ? headlinesRes.value : [],
        weather: weatherRes.status === 'fulfilled' ? weatherRes.value : null,
        weatherError:
          weatherRes.status === 'rejected'
            ? weatherRes.reason instanceof Error
              ? weatherRes.reason.message
              : 'Weather unavailable'
            : null,
        markets: marketsRes.status === 'fulfilled' ? marketsRes.value : null,
      });
    } catch (err) {
      res.status(500).json({
        message: err instanceof Error ? err.message : 'Failed to fetch live world intelligence.',
      });
    }
  });

  // Android Studio Project Tree & File Viewer + Zip Export (Module 30)
  app.get('/api/android/tree', (_req, res) => {
    const files = listFilesRecursive(ANDROID_ROOT);
    res.json({ root: 'android-app', totalFiles: files.length, files });
  });

  app.get('/api/android/file', (req, res) => {
    const relPath = String(req.query.path ?? '');
    if (!relPath || relPath.includes('..')) {
      res.status(400).json({ message: 'Invalid file path.' });
      return;
    }
    const target = path.resolve(ANDROID_ROOT, relPath);
    if (!target.startsWith(ANDROID_ROOT) || !fs.existsSync(target) || fs.statSync(target).isDirectory()) {
      res.status(404).json({ message: 'File not found.' });
      return;
    }
    const content = fs.readFileSync(target, 'utf-8');
    res.json({ path: relPath, content });
  });

  app.get('/api/android/download', async (_req, res) => {
    try {
      const files = listFilesRecursive(ANDROID_ROOT);
      if (files.length === 0) {
        res.status(404).json({ message: 'Android project files not found.' });
        return;
      }
      const zip = new JSZip();
      for (const f of files) {
        const content = fs.readFileSync(path.join(ANDROID_ROOT, f.path));
        zip.file(`JunaidAI-Android/${f.path}`, content);
      }
      const buffer = await zip.generateAsync({ type: 'nodebuffer', compression: 'DEFLATE' });
      res.setHeader('Content-Type', 'application/zip');
      res.setHeader('Content-Disposition', 'attachment; filename="JunaidAI-Android-Project.zip"');
      res.send(buffer);
    } catch (err) {
      res.status(500).json({ message: err instanceof Error ? err.message : 'Failed to package Android project.' });
    }
  });

  if (process.env.NODE_ENV === 'production') {
    const distPath = path.resolve(process.cwd(), 'dist');
    app.use(express.static(distPath));
    app.get('*', (_req, res) => {
      res.sendFile(path.join(distPath, 'index.html'));
    });
  } else {
    const { createServer: createViteServer } = await import('vite');
    const vite = await createViteServer({
      server: { middlewareMode: true },
      appType: 'spa',
    });
    app.use(vite.middlewares);
  }

  const httpServer = http.createServer(app);

  // Bidirectional Real-Time Voice-to-Voice WebSocket Bridge (/live -> gemini-4-live)
  const wss = new WebSocketServer({ server: httpServer, path: '/live' });

  wss.on('connection', (clientWs: WebSocket) => {
    let session: Awaited<ReturnType<typeof liveAi.live.connect>> | null = null;
    let closed = false;
    let sessionGoogleToken: string | undefined;

    const sendClient = (payload: Record<string, unknown>) => {
      if (clientWs.readyState === WebSocket.OPEN) {
        clientWs.send(JSON.stringify(payload));
      }
    };

    clientWs.on('message', async (raw) => {
      try {
        const msg = JSON.parse(raw.toString()) as {
          type?: string;
          audio?: string;
          video?: string;
          text?: string;
          voiceName?: string;
          googleAccessToken?: string;
          context?: ClientContextPayload;
        };

        if (msg.type === 'update_google_token') {
          sessionGoogleToken = msg.googleAccessToken || undefined;
        } else if (msg.type === 'start') {
          ensureApiKey();
          sessionGoogleToken = msg.googleAccessToken || undefined;
          const sysText = buildSystemInstruction({
            ...(msg.context ?? {}),
            workspaceConnected: Boolean(sessionGoogleToken || msg.context?.workspaceConnected),
            mode: 'voice',
          });
          const voiceName = msg.voiceName || 'Zephyr';

          session = await liveAi.live.connect({
            model: 'gemini-4-live',
            config: {
              responseModalities: [Modality.AUDIO],
              speechConfig: {
                voiceConfig: { prebuiltVoiceConfig: { voiceName } },
              },
              inputAudioTranscription: {},
              outputAudioTranscription: {},
              tools: [{ functionDeclarations: LIVE_FUNCTION_DECLARATIONS }],
              systemInstruction: sysText,
            },
            callbacks: {
              onopen: () => {
                sendClient({ type: 'ready' });
              },
              onmessage: async (liveMsg: LiveServerMessage) => {
                if (closed) return;
                const sc = liveMsg.serverContent;
                if (sc?.inputTranscription?.text) {
                  sendClient({ type: 'inputTranscript', text: sc.inputTranscription.text });
                }
                if (sc?.outputTranscription?.text) {
                  sendClient({ type: 'outputTranscript', text: sc.outputTranscription.text });
                }
                for (const part of sc?.modelTurn?.parts ?? []) {
                  if (part.inlineData?.data) {
                    sendClient({ type: 'audio', data: part.inlineData.data });
                  }
                }
                if (sc?.interrupted) {
                  sendClient({ type: 'interrupted' });
                }
                if (sc?.turnComplete) {
                  sendClient({ type: 'turnComplete' });
                }
                for (const call of liveMsg.toolCall?.functionCalls ?? []) {
                  const args = (call.args ?? {}) as Record<string, unknown>;
                  let outcome: Record<string, unknown> = { ok: true, applied: args };
                  if (call.name === 'save_memory') {
                    const content = String(args.content ?? '');
                    const title = String(args.title ?? '');
                    if (SENSITIVE_PATTERN.test(content) || SENSITIVE_PATTERN.test(title)) {
                      outcome = {
                        ok: false,
                        blocked: true,
                        reason: 'Passwords, OTPs, and PINs cannot be stored in memory.',
                      };
                    } else {
                      sendClient({ type: 'tool_action', name: call.name, args });
                    }
                  } else if (call.name === 'fetch_workspace_data') {
                    outcome = await executeWorkspaceRead(
                      String(args.service ?? ''),
                      args.query ? String(args.query) : undefined,
                      sessionGoogleToken
                    );
                    sendClient({ type: 'tool_action', name: call.name, args });
                  } else if (call.name === 'prepare_workspace_action') {
                    outcome = { ok: true, pendingConfirmation: true, draft: args };
                    sendClient({ type: 'tool_action', name: call.name, args });
                  } else if (call.name === 'fetch_live_news') {
                    const items = await fetchLiveNews({
                      category: args.category ? String(args.category) : 'top',
                      query: args.query ? String(args.query) : undefined,
                      language: args.language ? String(args.language) : undefined,
                      limit: 6,
                    });
                    outcome = { ok: true, headlines: items };
                    sendClient({ type: 'tool_action', name: call.name, args });
                  } else if (call.name === 'fetch_live_weather') {
                    try {
                      const weather = await fetchLiveWeather(String(args.city ?? 'New Delhi'));
                      outcome = { ok: true, weather };
                    } catch (wxErr) {
                      outcome = { ok: false, error: wxErr instanceof Error ? wxErr.message : 'Weather unavailable' };
                    }
                    sendClient({ type: 'tool_action', name: call.name, args });
                  } else if (call.name === 'fetch_live_markets') {
                    try {
                      const markets = await fetchLiveMarkets();
                      outcome = { ok: true, markets };
                    } catch (mkErr) {
                      outcome = { ok: false, error: mkErr instanceof Error ? mkErr.message : 'Market unavailable' };
                    }
                    sendClient({ type: 'tool_action', name: call.name, args });
                  } else if (call.name === 'fetch_live_knowledge') {
                    const knowledge = await fetchLiveKnowledge(String(args.query ?? ''));
                    outcome = { ok: true, knowledge };
                    sendClient({ type: 'tool_action', name: call.name, args });
                  } else {
                    sendClient({ type: 'tool_action', name: call.name, args });
                  }

                  session?.sendToolResponse({
                    functionResponses: [
                      {
                        id: call.id,
                        name: call.name,
                        response: outcome,
                      },
                    ],
                  });
                }
              },
              onerror: (err) => {
                sendClient({ type: 'error', message: err?.message || 'Live voice connection error.' });
              },
              onclose: () => {
                if (!closed) sendClient({ type: 'closed' });
              },
            },
          });
        } else if (msg.type === 'audio' && msg.audio && session) {
          session.sendRealtimeInput({
            audio: { data: msg.audio, mimeType: 'audio/pcm;rate=16000' },
          });
        } else if (msg.type === 'video' && msg.video && session) {
          session.sendRealtimeInput({
            video: {
              data: msg.video.replace(/^data:image\/\w+;base64,/, ''),
              mimeType: 'image/jpeg',
            },
          });
        } else if (msg.type === 'text' && msg.text && session) {
          session.sendRealtimeInput({ text: msg.text });
        }
      } catch (err) {
        const info = classifyGeminiError(err);
        sendClient({ type: 'error', message: info.message });
      }
    });

    clientWs.on('close', () => {
      closed = true;
      try {
        session?.close();
      } catch {
        // ignore
      }
      session = null;
    });
  });

  startLiveIntelAutoSync();

  httpServer.listen(PORT, '0.0.0.0', () => {
    console.log(`JUNAID AI server running at http://0.0.0.0:${PORT}`);
  });
}

startServer().catch((err) => {
  console.error('Failed to start server:', err);
  process.exit(1);
});
