import appIconUrl from '@repo/assets/brand/app-icon.svg';

/**
 * Canonical PocketIon Obsidian micro-gradient squircle badge matching `assets/brand/icon-spec.json`.
 * Preserves deep obsidian contrast with a focused Ion Blue orbital glow in both Dark and Light modes.
 */
export function PocketIonBrandBadge({ className = 'h-7 w-7' }: { className?: string }) {
  return (
    <span
      className={`relative inline-flex shrink-0 items-center justify-center overflow-hidden rounded-[22.4%] shadow-sm ${className}`}
      style={{
        background:
          'radial-gradient(circle at 50% 47.6%, rgba(91,146,255,0.22) 0%, rgba(49,91,224,0.09) 48%, transparent 72%), linear-gradient(180deg, #151820 0%, #0D0F15 52%, #07080C 100%)',
        boxShadow: 'inset 0 0 0 1px rgba(255, 255, 255, 0.16)',
      }}
      aria-hidden="true"
    >
      <img
        src={appIconUrl}
        alt=""
        className="h-[88%] w-[88%] select-none object-contain"
        draggable={false}
      />
    </span>
  );
}

/**
 * Canonical PocketIon wordmark with explicit top-and-bottom horizontal crossbars on uppercase `I`
 * so `PocketIon` always reads unmistakably as `Pocket` + `Ion` (never `Pocketlon`).
 */
export function PocketIonWordmark({
  className = 'text-[16.5px]',
}: {
  className?: string;
}) {
  return (
    <span
      className={`inline-flex items-baseline font-sans font-semibold tracking-[-0.02em] text-brand-ink select-none ${className}`}
      aria-label="PocketIon"
    >
      <span>Pocket</span>
      <svg
        viewBox="0 0 11 16"
        className="mx-[0.04em] inline-block h-[0.735em] w-[0.505em] translate-y-[0.01em] fill-current"
        aria-hidden="true"
      >
        <rect x="0.8" y="0" width="9.4" height="2.25" rx="0.65" />
        <rect x="4.15" y="0" width="2.7" height="16" />
        <rect x="0.8" y="13.75" width="9.4" height="2.25" rx="0.65" />
      </svg>
      <span>on</span>
    </span>
  );
}
