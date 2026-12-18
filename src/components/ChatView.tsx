import { useCallback, useEffect, useRef, useState } from 'react';
import {
  ArrowLeft,
  Camera,
  Check,
  ExternalLink,
  ListChecks,
  Phone,
  Send,
  ShieldAlert,
  Square,
  SwitchCamera,
  X,
} from 'lucide-react';
import type { ChatMessage, OrbState, SupportedLanguage, TaskPlan } from '../types';

interface ChatViewProps {
  messages: ChatMessage[];
  orbState: OrbState;
  plans: TaskPlan[];
  preferredLanguage: SupportedLanguage;
  onChangeLanguage: (lang: SupportedLanguage) => void;
  onSendMessage: (text: string, imageBase64?: string) => Promise<void>;
  onStopGenerating: () => void;
  onConfirmDraft: (msgId: string) => void;
  onCancelDraft: (msgId: string) => void;
  onConfirmWorkspaceDraft: (msgId: string) => Promise<void>;
  onCancelWorkspaceDraft: (msgId: string) => void;
  onOpenPlan: (planId: string) => void;
  onBackHome: () => void;
}

const SENSITIVE_WARN = /(password|otp|pin\b|cvv|card number)/i;

export function ChatView({
  messages,
  orbState,
  plans,
  preferredLanguage,
  onChangeLanguage,
  onSendMessage,
  onStopGenerating,
  onConfirmDraft,
  onCancelDraft,
  onConfirmWorkspaceDraft,
  onCancelWorkspaceDraft,
  onOpenPlan,
  onBackHome,
}: ChatViewProps) {
  const [input, setInput] = useState('');
  const [cameraOpen, setCameraOpen] = useState(false);
  const [cameraFacing, setCameraFacing] = useState<'user' | 'environment'>('environment');
  const [cameraError, setCameraError] = useState<string | null>(null);
  const [capturedPhoto, setCapturedPhoto] = useState<string | null>(null);

  const endRef = useRef<HTMLDivElement | null>(null);
  const videoRef = useRef<HTMLVideoElement | null>(null);
  const streamRef = useRef<MediaStream | null>(null);

  const isBusy = orbState === 'thinking' || orbState === 'acting';

  useEffect(() => {
    endRef.current?.scrollIntoView({ behavior: 'smooth' });
  }, [messages.length, isBusy]);

  const stopCamera = useCallback(() => {
    streamRef.current?.getTracks().forEach((t) => t.stop());
    streamRef.current = null;
    if (videoRef.current) videoRef.current.srcObject = null;
    setCameraOpen(false);
  }, []);

  useEffect(() => {
    return () => {
      stopCamera();
    };
  }, [stopCamera]);

  const openRealCamera = async (overrideFacing?: 'user' | 'environment') => {
    setCameraError(null);
    streamRef.current?.getTracks().forEach((t) => t.stop());
    streamRef.current = null;

    const facing = overrideFacing ?? cameraFacing;
    if (!navigator.mediaDevices?.getUserMedia) {
      setCameraError('Real camera API is unavailable on this browser.');
      return;
    }

    try {
      const stream = await navigator.mediaDevices.getUserMedia({
        video: { facingMode: { ideal: facing }, width: { ideal: 640 }, height: { ideal: 480 } },
        audio: false,
      });
      streamRef.current = stream;
      setCameraOpen(true);
      window.requestAnimationFrame(() => {
        if (videoRef.current) {
          videoRef.current.srcObject = stream;
          videoRef.current.play().catch(() => {});
        }
      });
    } catch (err) {
      setCameraError(err instanceof Error ? `Camera error: ${err.message}` : 'Camera permission denied.');
      stopCamera();
    }
  };

  const snapPhoto = () => {
    const v = videoRef.current;
    if (!v || v.readyState < 2 || v.videoWidth === 0) return;
    const targetW = Math.min(640, v.videoWidth);
    const targetH = Math.max(1, Math.round((targetW * v.videoHeight) / v.videoWidth));
    const canvas = document.createElement('canvas');
    canvas.width = targetW;
    canvas.height = targetH;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;
    ctx.drawImage(v, 0, 0, targetW, targetH);
    setCapturedPhoto(canvas.toDataURL('image/jpeg', 0.78));
    stopCamera();
  };

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    const text = input.trim() || (capturedPhoto ? 'Dekhiye is real camera photo mein kya hai?' : '');
    if (!text || isBusy) return;
    const photoToSend = capturedPhoto ?? undefined;
    setInput('');
    setCapturedPhoto(null);
    await onSendMessage(text, photoToSend);
  };

  const hasSensitiveHint = SENSITIVE_WARN.test(input);

  return (
    <div className="flex flex-col h-full">
      {/* Compact Header */}
      <div className="flex items-center justify-between px-4 py-2.5 border-b border-emerald-500/15 bg-[#060E0A]/90 backdrop-blur-md shrink-0">
        <button
          type="button"
          onClick={() => {
            stopCamera();
            onBackHome();
          }}
          className="min-h-[44px] min-w-[44px] px-2.5 rounded-xl bg-[#0B1510] border border-emerald-500/20 text-emerald-200 flex items-center gap-1.5 text-xs font-medium cursor-pointer"
        >
          <ArrowLeft className="w-4 h-4" />
          <span>Home</span>
        </button>

        <div className="text-center">
          <div className="font-display text-sm font-semibold text-emerald-50">JUNAID AI Chat</div>
          <div className="text-[11px] text-emerald-400/80">
            {isBusy ? 'Ji Boss, soch raha hoon…' : 'Hinglish · Hindi · English · Urdu'}
          </div>
        </div>

        <select
          aria-label="Chat Language"
          value={preferredLanguage}
          onChange={(e) => onChangeLanguage(e.target.value as SupportedLanguage)}
          className="min-h-[38px] bg-[#0B1510] border border-emerald-500/20 rounded-xl px-2 text-[11px] text-emerald-100 cursor-pointer"
        >
          {(['Auto', 'Hinglish', 'Hindi', 'English', 'Urdu', 'Arabic'] as SupportedLanguage[]).map((l) => (
            <option key={l} value={l} className="bg-[#060E0A] text-emerald-100">
              {l}
            </option>
          ))}
        </select>
      </div>

      {/* Messages Feed */}
      <div className="flex-1 overflow-y-auto px-4 py-4 space-y-3.5">
        {messages.length === 0 && (
          <div className="mt-8 text-center space-y-3 px-4">
            <p className="text-sm text-emerald-100/90 font-medium">
              Assalamualaikum Boss, farmaiye aaj aapki kya madad kar sakta hoon?
            </p>
            <div className="flex flex-wrap justify-center gap-2 pt-2">
              {[
                'Aaj ki taza breaking news sunao',
                'Aaj ka weather aur Bitcoin / Dollar rate kya hai?',
                'Mera Gmail aur Calendar check karo',
                'Remind me in 5 minutes to charge my phone',
              ].map((prompt) => (
                <button
                  key={prompt}
                  type="button"
                  onClick={() => onSendMessage(prompt)}
                  className="text-left text-xs px-3 py-2 rounded-xl bg-[#0B1510] border border-emerald-500/25 text-emerald-200 hover:border-emerald-400/50 transition-colors cursor-pointer"
                >
                  {prompt}
                </button>
              ))}
            </div>
          </div>
        )}

        {messages.map((msg) => {
          const isUser = msg.role === 'user';
          const linkedPlan = msg.planId ? plans.find((p) => p.id === msg.planId) : undefined;
          return (
            <div key={msg.id} className={`flex flex-col ${isUser ? 'items-end' : 'items-start'}`}>
              <div
                className={`max-w-[88%] rounded-2xl px-4 py-3 text-sm leading-relaxed ${
                  isUser
                    ? 'bg-emerald-600/25 border border-emerald-400/35 text-emerald-50'
                    : msg.error
                    ? 'bg-rose-950/60 border border-rose-500/40 text-rose-100'
                    : 'bg-[#0B1510] border border-emerald-500/20 text-emerald-50'
                }`}
              >
                {msg.imagePreview && (
                  <img
                    src={msg.imagePreview}
                    alt="Captured real camera photo"
                    className="mb-2.5 w-full max-h-48 object-cover rounded-xl border border-emerald-500/30"
                  />
                )}

                {msg.toolBadges && msg.toolBadges.length > 0 && (
                  <div className="mb-2 text-[11px] text-emerald-300/90 font-mono-tabular">
                    {msg.toolBadges.join(' · ')}
                  </div>
                )}

                <p className="whitespace-pre-wrap break-words">
                  {msg.text || (isBusy ? 'Ji Boss…' : '')}
                </p>

                {/* Grounded Search Citations */}
                {msg.citations && msg.citations.length > 0 && (
                  <div className="mt-2.5 pt-2 border-t border-emerald-500/15 space-y-1">
                    <div className="text-[11px] text-emerald-400/80">Sources</div>
                    {msg.citations.slice(0, 4).map((c, idx) => (
                      <a
                        key={`${c.url}-${idx}`}
                        href={c.url}
                        target="_blank"
                        rel="noopener noreferrer"
                        className="flex items-center gap-1.5 text-xs text-emerald-300 hover:underline truncate"
                      >
                        <ExternalLink className="w-3 h-3 shrink-0" />
                        <span className="truncate">{c.title || c.url}</span>
                      </a>
                    ))}
                  </div>
                )}

                {/* Communication Confirmation Card */}
                {msg.draft && (
                  <div className="mt-3 p-3 rounded-xl bg-[#060E0A] border border-emerald-500/30 space-y-2">
                    <div className="flex items-center justify-between text-xs text-emerald-300 font-medium">
                      <span>
                        {msg.draft.channel === 'call'
                          ? `Call Confirmation · ${msg.draft.recipient}`
                          : `${msg.draft.channel.toUpperCase()} Draft · ${msg.draft.recipient}`}
                      </span>
                      <span className="font-mono-tabular text-[11px] text-emerald-400/80">
                        {msg.draft.status.replace('_', ' ')}
                      </span>
                    </div>
                    {msg.draft.body && (
                      <p className="text-xs text-emerald-100/90 bg-[#0B1510] p-2 rounded-lg">
                        {msg.draft.body}
                      </p>
                    )}
                    {msg.draft.status === 'pending_confirmation' && (
                      <div className="flex gap-2 pt-1">
                        <button
                          type="button"
                          onClick={() => onConfirmDraft(msg.id)}
                          className="flex-1 min-h-[40px] rounded-lg bg-emerald-500 text-[#031009] text-xs font-semibold flex items-center justify-center gap-1.5 cursor-pointer"
                        >
                          {msg.draft.channel === 'call' ? <Phone className="w-3.5 h-3.5" /> : <Check className="w-3.5 h-3.5" />}
                          <span>{msg.draft.channel === 'call' ? 'Open Dialer' : 'Approve & Open'}</span>
                        </button>
                        <button
                          type="button"
                          onClick={() => onCancelDraft(msg.id)}
                          className="min-h-[40px] px-3 rounded-lg bg-[#0B1510] border border-emerald-500/20 text-emerald-200 text-xs flex items-center gap-1 cursor-pointer"
                        >
                          <X className="w-3.5 h-3.5" />
                          <span>Cancel</span>
                        </button>
                      </div>
                    )}
                  </div>
                )}

                {/* Google Workspace Mutation Confirmation Card */}
                {msg.workspaceDraft && (
                  <div className="mt-3 p-3 rounded-xl bg-[#060E0A] border border-emerald-400/35 space-y-2">
                    <div className="flex items-center justify-between text-xs text-emerald-300 font-semibold">
                      <span>Google Apps Confirmation · {msg.workspaceDraft.action.replace(/_/g, ' ')}</span>
                      <span className="font-mono-tabular text-[11px] text-emerald-400/80">
                        {msg.workspaceDraft.status.replace('_', ' ')}
                      </span>
                    </div>
                    <p className="text-xs text-emerald-100/90 leading-relaxed">
                      {msg.workspaceDraft.summary}
                    </p>
                    {msg.workspaceDraft.resultText && (
                      <p className="text-[11px] text-emerald-300 font-medium">
                        {msg.workspaceDraft.resultText}
                      </p>
                    )}
                    {msg.workspaceDraft.errorText && (
                      <p className="text-[11px] text-rose-300">
                        {msg.workspaceDraft.errorText}
                      </p>
                    )}
                    {msg.workspaceDraft.status === 'pending_confirmation' && (
                      <div className="flex gap-2 pt-1">
                        <button
                          type="button"
                          onClick={() => void onConfirmWorkspaceDraft(msg.id)}
                          className="flex-1 min-h-[40px] rounded-lg bg-emerald-500 text-[#031009] text-xs font-semibold flex items-center justify-center gap-1.5 cursor-pointer"
                        >
                          <Check className="w-3.5 h-3.5" />
                          <span>Confirm &amp; Execute</span>
                        </button>
                        <button
                          type="button"
                          onClick={() => onCancelWorkspaceDraft(msg.id)}
                          className="min-h-[40px] px-3 rounded-lg bg-[#0B1510] border border-emerald-500/20 text-emerald-200 text-xs flex items-center gap-1 cursor-pointer"
                        >
                          <X className="w-3.5 h-3.5" />
                          <span>Cancel</span>
                        </button>
                      </div>
                    )}
                  </div>
                )}

                {/* Native App Launch Action Card */}
                {msg.appLaunch && (
                  <a
                    href={msg.appLaunch.intentUrl}
                    className="mt-3 w-full text-left p-2.5 rounded-xl bg-[#060E0A] border border-emerald-400/40 hover:border-emerald-300 flex items-center justify-between gap-2 text-xs text-emerald-100"
                  >
                    <span className="truncate font-medium">
                      Open {msg.appLaunch.appName} App
                      {msg.appLaunch.searchQuery ? ` · "${msg.appLaunch.searchQuery}"` : ''}
                    </span>
                    <ExternalLink className="w-3.5 h-3.5 text-emerald-400 shrink-0" />
                  </a>
                )}

                {/* Linked Task Plan Card */}
                {linkedPlan && (
                  <button
                    type="button"
                    onClick={() => onOpenPlan(linkedPlan.id)}
                    className="mt-3 w-full text-left p-2.5 rounded-xl bg-[#060E0A] border border-emerald-500/30 hover:border-emerald-400/50 flex items-center justify-between gap-2 cursor-pointer"
                  >
                    <div className="flex items-center gap-2 min-w-0">
                      <ListChecks className="w-4 h-4 text-emerald-400 shrink-0" />
                      <div className="truncate text-xs text-emerald-100">
                        {linkedPlan.goal} ({linkedPlan.steps.length} steps)
                      </div>
                    </div>
                    <span className="text-[11px] text-emerald-400 shrink-0">Inspect</span>
                  </button>
                )}
              </div>
              <span className="mt-1 px-1 text-[10px] text-emerald-500/60 font-mono-tabular">
                {new Date(msg.timestamp).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}
              </span>
            </div>
          );
        })}
        <div ref={endRef} />
      </div>

      {/* Viewfinder-Free Real Hardware Camera (video kept off-screen so frames decode without showing preview) */}
      <video
        ref={videoRef}
        autoPlay
        playsInline
        muted
        className="pointer-events-none opacity-0 fixed bottom-0 right-0 w-16 h-16 -z-10"
      />
      {cameraOpen && (
        <div className="mx-3 mb-2 rounded-2xl bg-[#07110C] border border-emerald-400/40 px-3 py-2 flex items-center justify-between gap-2 shadow-xl shrink-0">
          <div className="flex items-center gap-1.5 text-[11px] text-emerald-300 font-medium min-w-0">
            <span className="w-2 h-2 rounded-full bg-emerald-400 animate-pulse shrink-0" />
            <span className="truncate">Camera Ready (Screen Hidden)</span>
          </div>
          <div className="flex items-center gap-1.5 shrink-0">
            <button
              type="button"
              onClick={snapPhoto}
              className="px-3 py-1.5 rounded-xl bg-emerald-500 text-[#031009] text-xs font-semibold cursor-pointer"
            >
              Snap Photo
            </button>
            <button
              type="button"
              onClick={() => {
                const next = cameraFacing === 'user' ? 'environment' : 'user';
                setCameraFacing(next);
                void openRealCamera(next);
              }}
              aria-label="Flip Camera"
              className="p-1.5 rounded-lg text-emerald-300 hover:bg-emerald-500/15 cursor-pointer"
            >
              <SwitchCamera className="w-3.5 h-3.5" />
            </button>
            <button
              type="button"
              onClick={stopCamera}
              aria-label="Close Camera"
              className="p-1.5 rounded-lg text-rose-300 hover:bg-rose-500/15 cursor-pointer"
            >
              <X className="w-3.5 h-3.5" />
            </button>
          </div>
        </div>
      )}

      {/* Bottom Input Bar */}
      <div className="p-3 border-t border-emerald-500/15 bg-[#060E0A]/95 shrink-0">
        {cameraError && (
          <div className="mb-2 text-[11px] text-rose-200 bg-rose-950/50 border border-rose-500/30 rounded-lg px-2.5 py-1.5">
            {cameraError}
          </div>
        )}

        {capturedPhoto && (
          <div className="mb-2 flex items-center justify-between gap-2 p-2 rounded-xl bg-[#0B1510] border border-emerald-500/30">
            <div className="flex items-center gap-2.5">
              <img
                src={capturedPhoto}
                alt="Ready to send"
                className="w-12 h-12 rounded-lg object-cover border border-emerald-400/30"
              />
              <span className="text-xs text-emerald-200">Real camera photo attached</span>
            </div>
            <button
              type="button"
              onClick={() => setCapturedPhoto(null)}
              aria-label="Remove attached photo"
              className="p-1.5 text-rose-300 cursor-pointer"
            >
              <X className="w-4 h-4" />
            </button>
          </div>
        )}

        {hasSensitiveHint && (
          <div className="mb-2 flex items-center gap-2 text-[11px] text-amber-300 bg-amber-950/50 border border-amber-500/30 rounded-lg px-2.5 py-1.5">
            <ShieldAlert className="w-3.5 h-3.5 shrink-0" />
            <span>Do not send passwords, OTPs, or banking PINs. Use Android Autofill Vault instead.</span>
          </div>
        )}

        <form onSubmit={submit} className="flex items-center gap-2">
          <button
            type="button"
            onClick={() => {
              if (cameraOpen) stopCamera();
              else void openRealCamera();
            }}
            aria-label={cameraOpen ? 'Close Real Camera' : 'Open Real Camera'}
            className={`min-h-[46px] min-w-[46px] rounded-xl border flex items-center justify-center cursor-pointer ${
              cameraOpen
                ? 'bg-emerald-500/20 border-emerald-400 text-emerald-300'
                : 'bg-[#0B1510] border-emerald-500/25 text-emerald-300'
            }`}
          >
            <Camera className="w-4 h-4" />
          </button>

          <input
            type="text"
            value={input}
            onChange={(e) => setInput(e.target.value)}
            placeholder="Ji Boss, likhein..."
            className="flex-1 min-h-[46px] bg-[#0B1510] border border-emerald-500/25 rounded-xl px-3.5 text-sm text-emerald-50 placeholder:text-emerald-500/55 focus:outline-none focus:border-emerald-400"
          />
          {isBusy ? (
            <button
              type="button"
              onClick={onStopGenerating}
              aria-label="Stop Response"
              className="min-h-[46px] min-w-[46px] rounded-xl bg-rose-900/80 border border-rose-500/40 text-rose-100 flex items-center justify-center cursor-pointer"
            >
              <Square className="w-4 h-4 fill-current" />
            </button>
          ) : (
            <button
              type="submit"
              disabled={!input.trim() && !capturedPhoto}
              aria-label="Send Message"
              className="min-h-[46px] min-w-[46px] rounded-xl bg-emerald-500 disabled:bg-emerald-950 disabled:text-emerald-700 text-[#031009] flex items-center justify-center transition-colors cursor-pointer"
            >
              <Send className="w-4 h-4" />
            </button>
          )}
        </form>
      </div>
    </div>
  );
}
