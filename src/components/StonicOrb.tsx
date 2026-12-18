import { useEffect, useRef } from 'react';
import { Square } from 'lucide-react';
import type { OrbState } from '../types';

interface StonicOrbProps {
  state: OrbState;
  size?: 'lg' | 'md' | 'sm';
  audioLevel?: number;
  showTerminate?: boolean;
  onTerminate?: () => void;
  activeModuleLabel?: string;
}

/**
 * Stonic-inspired glowing emerald particle sphere orb inside a chamfered dark frame.
 * Matches the visual aesthetic of the reference Stonic AI video in mobile scale.
 */
export function StonicOrb({
  state,
  size = 'lg',
  audioLevel = 0,
  showTerminate = false,
  onTerminate,
  activeModuleLabel,
}: StonicOrbProps) {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const stateRef = useRef<OrbState>(state);
  const levelRef = useRef<number>(audioLevel);

  useEffect(() => {
    stateRef.current = state;
  }, [state]);

  useEffect(() => {
    levelRef.current = audioLevel;
  }, [audioLevel]);

  const pixelDim = size === 'lg' ? 236 : size === 'md' ? 168 : 112;

  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;

    const dpr = Math.min(window.devicePixelRatio || 1, 2);
    canvas.width = pixelDim * dpr;
    canvas.height = pixelDim * dpr;
    ctx.scale(dpr, dpr);

    // Fibonacci sphere points
    const count = size === 'lg' ? 420 : 280;
    const points: Array<{ x: number; y: number; z: number; phase: number }> = [];
    const goldenRatio = (1 + Math.sqrt(5)) / 2;
    for (let i = 0; i < count; i++) {
      const theta = (2 * Math.PI * i) / goldenRatio;
      const phi = Math.acos(1 - (2 * (i + 0.5)) / count);
      points.push({
        x: Math.cos(theta) * Math.sin(phi),
        y: Math.sin(theta) * Math.sin(phi),
        z: Math.cos(phi),
        phase: (i * 0.37) % (Math.PI * 2),
      });
    }

    let animId = 0;
    let angleY = 0;
    let angleX = 0.22;

    const render = (now: number) => {
      const t = now * 0.001;
      const curState = stateRef.current;
      const level = levelRef.current;

      ctx.clearRect(0, 0, pixelDim, pixelDim);

      const cx = pixelDim / 2;
      const cy = pixelDim / 2;
      const baseRadius = pixelDim * 0.34;

      const speedMult =
        curState === 'thinking'
          ? 2.4
          : curState === 'acting'
          ? 2.8
          : curState === 'speaking'
          ? 1.7
          : curState === 'listening'
          ? 1.4
          : 0.65;

      angleY += 0.008 * speedMult;
      angleX = 0.24 + Math.sin(t * 0.6) * 0.08;

      const pulseAmp =
        curState === 'speaking'
          ? 0.09 + level * 0.14
          : curState === 'listening'
          ? 0.06 + level * 0.16
          : curState === 'thinking' || curState === 'acting'
          ? 0.08
          : 0.03;

      // Ambient emerald radial core glow
      const glow = ctx.createRadialGradient(cx, cy, 4, cx, cy, baseRadius * 1.45);
      if (curState === 'acting') {
        glow.addColorStop(0, 'rgba(52, 211, 153, 0.42)');
        glow.addColorStop(0.5, 'rgba(16, 185, 129, 0.16)');
        glow.addColorStop(1, 'rgba(4, 8, 6, 0)');
      } else if (curState === 'thinking') {
        glow.addColorStop(0, 'rgba(110, 231, 183, 0.38)');
        glow.addColorStop(0.5, 'rgba(5, 150, 105, 0.16)');
        glow.addColorStop(1, 'rgba(4, 8, 6, 0)');
      } else {
        glow.addColorStop(0, 'rgba(34, 197, 94, 0.34)');
        glow.addColorStop(0.55, 'rgba(16, 185, 129, 0.12)');
        glow.addColorStop(1, 'rgba(4, 8, 6, 0)');
      }
      ctx.fillStyle = glow;
      ctx.beginPath();
      ctx.arc(cx, cy, baseRadius * 1.45, 0, Math.PI * 2);
      ctx.fill();

      // Subtle outer orbital ring
      ctx.strokeStyle =
        curState === 'idle' ? 'rgba(16, 185, 129, 0.16)' : 'rgba(52, 211, 153, 0.34)';
      ctx.lineWidth = 1;
      ctx.beginPath();
      ctx.arc(cx, cy, baseRadius * 1.18, 0, Math.PI * 2);
      ctx.stroke();

      const cosY = Math.cos(angleY);
      const sinY = Math.sin(angleY);
      const cosX = Math.cos(angleX);
      const sinX = Math.sin(angleX);

      // Project & depth-sort particles
      const projected: Array<{ px: number; py: number; pz: number; alpha: number; r: number; hot: boolean }> = [];

      for (let i = 0; i < points.length; i++) {
        const p = points[i];
        const wave = 1 + Math.sin(t * 3.2 + p.phase) * pulseAmp;
        const x0 = p.x * wave;
        const y0 = p.y * wave;
        const z0 = p.z * wave;

        // Rotate Y
        const x1 = x0 * cosY - z0 * sinY;
        const z1 = x0 * sinY + z0 * cosY;
        // Rotate X
        const y2 = y0 * cosX - z1 * sinX;
        const z2 = y0 * sinX + z1 * cosX;

        const depth = (z2 + 1.4) / 2.4; // 0.16 to 1.0
        const px = cx + x1 * baseRadius;
        const py = cy + y2 * baseRadius;
        const alpha = Math.max(0.14, Math.min(0.98, depth * 0.95));
        const r = (size === 'lg' ? 1.05 : 0.85) + depth * 1.25;
        const hot = curState === 'acting' && i % 19 === 0;
        projected.push({ px, py, pz: z2, alpha, r, hot });
      }

      projected.sort((a, b) => a.pz - b.pz);

      for (const pt of projected) {
        ctx.fillStyle = pt.hot
          ? `rgba(251, 191, 36, ${pt.alpha})`
          : `rgba(74, 222, 128, ${pt.alpha})`;
        ctx.beginPath();
        ctx.arc(pt.px, pt.py, pt.r, 0, Math.PI * 2);
        ctx.fill();
      }

      // Inner bright core nucleus
      const coreGrad = ctx.createRadialGradient(cx, cy, 0, cx, cy, baseRadius * 0.28);
      coreGrad.addColorStop(0, 'rgba(209, 250, 229, 0.72)');
      coreGrad.addColorStop(0.5, 'rgba(52, 211, 153, 0.25)');
      coreGrad.addColorStop(1, 'rgba(16, 185, 129, 0)');
      ctx.fillStyle = coreGrad;
      ctx.beginPath();
      ctx.arc(cx, cy, baseRadius * 0.28, 0, Math.PI * 2);
      ctx.fill();

      animId = requestAnimationFrame(render);
    };

    animId = requestAnimationFrame(render);
    return () => cancelAnimationFrame(animId);
  }, [pixelDim, size]);

  const stateLabel =
    state === 'listening'
      ? 'Listening'
      : state === 'thinking'
      ? 'Thinking'
      : state === 'speaking'
      ? 'Speaking'
      : state === 'acting'
      ? activeModuleLabel || 'Executing Task'
      : 'Ready';

  return (
    <div className="relative flex flex-col items-center select-none">
      {/* Stonic chamfered octagonal enclosure */}
      <div className="relative p-[1px] bg-gradient-to-b from-emerald-500/35 via-emerald-500/15 to-emerald-500/30 stonic-chamfer shadow-[0_0_45px_rgba(16,185,129,0.12)]">
        <div className="relative bg-[#060E0A] stonic-chamfer flex flex-col items-center justify-center px-5 py-4">
          <canvas
            ref={canvasRef}
            style={{ width: pixelDim, height: pixelDim }}
            className="block"
            aria-label={`JUNAID AI orb status: ${stateLabel}`}
          />

          <div className="mt-1 flex items-center gap-2 text-xs font-medium tracking-wide text-emerald-300/90">
            <span>{stateLabel}</span>
          </div>

          {showTerminate && onTerminate && (
            <button
              type="button"
              onClick={onTerminate}
              className="mt-3 min-h-[40px] px-5 py-2 bg-rose-950/80 hover:bg-rose-900/90 border border-rose-500/50 text-rose-100 text-xs font-semibold tracking-wider uppercase stonic-chamfer-sm flex items-center gap-2 transition-colors cursor-pointer"
            >
              <Square className="w-3.5 h-3.5 fill-current" />
              <span>Terminate</span>
            </button>
          )}
        </div>
      </div>
    </div>
  );
}
