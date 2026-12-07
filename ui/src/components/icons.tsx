// Line icons, 20px, stroke = currentColor. Kept inline: four icons don't justify an icon library.
const base = {
  width: 20,
  height: 20,
  viewBox: '0 0 24 24',
  fill: 'none',
  stroke: 'currentColor',
  strokeWidth: 1.6,
  strokeLinecap: 'round' as const,
  strokeLinejoin: 'round' as const,
  'aria-hidden': true,
};

export const RadarIcon = () => (
  <svg {...base}>
    <circle cx="12" cy="12" r="9" />
    <circle cx="12" cy="12" r="4.5" />
    <path d="M12 12l6.4-6.4" />
  </svg>
);

export const BoardIcon = () => (
  <svg {...base}>
    <rect x="3" y="4" width="5" height="16" />
    <rect x="9.5" y="4" width="5" height="11" />
    <rect x="16" y="4" width="5" height="7" />
  </svg>
);

export const LayersIcon = () => (
  <svg {...base}>
    <path d="M12 3l9 5-9 5-9-5 9-5z" />
    <path d="M3 13l9 5 9-5" />
  </svg>
);

export const ExitIcon = () => (
  <svg {...base}>
    <path d="M15 4h4v16h-4" />
    <path d="M10 8l-4 4 4 4" />
    <path d="M6 12h10" />
  </svg>
);

export const Logo = ({ size = 32 }: { size?: number }) => (
  <svg width={size} height={size} viewBox="0 0 32 32" aria-label="ZuriGeo">
    <rect width="32" height="32" rx="4" fill="#121820" stroke="#2a3541" />
    <circle cx="16" cy="16" r="10" fill="none" stroke="#3ddc97" strokeWidth="1.6" />
    <circle cx="16" cy="16" r="4.5" fill="none" stroke="#3ddc97" strokeWidth="1.6" opacity=".55" />
    <path d="M16 16 L23.5 9" stroke="#3ddc97" strokeWidth="1.6" strokeLinecap="round" />
    <circle cx="21" cy="19.5" r="1.6" fill="#ff5c5c" />
  </svg>
);
