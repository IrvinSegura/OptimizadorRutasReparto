import { tr } from '../lib/i18n'

/**
 * A still, flat illustration for the sign-in screen: a delivery truck on its way to a corner store, the city behind
 * and the day's route drawn over it. Drawn here (no image file) so it follows the brand colors and stays sharp.
 * The interesting parts sit low and to the right, because the sign-in screen cuts the upper left away.
 */
export function TruckScene() {
  return (
    <svg
      className="truck-scene"
      viewBox="0 0 800 1000"
      preserveAspectRatio="xMidYMax slice"
      role="img"
      aria-label={tr('Camión de reparto llegando a una tienda', 'Delivery truck arriving at a store')}
    >
      <defs>
        <linearGradient id="ts-sky" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" stopColor="#8fb4ff" />
          <stop offset="0.55" stopColor="#c7dbff" />
          <stop offset="1" stopColor="#eaf1ff" />
        </linearGradient>
        <linearGradient id="ts-cab" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" stopColor="#2f6bf0" />
          <stop offset="1" stopColor="#1a56db" />
        </linearGradient>
        <linearGradient id="ts-glass" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0" stopColor="#dbe8ff" />
          <stop offset="1" stopColor="#9fbef7" />
        </linearGradient>
      </defs>

      {/* Sky, sun and clouds */}
      <rect width="800" height="1000" fill="url(#ts-sky)" />
      <circle cx="640" cy="200" r="70" fill="#ffd27a" />
      <circle cx="640" cy="200" r="100" fill="#ffd27a" opacity="0.18" />
      <g fill="#ffffff" opacity="0.9">
        <path d="M470 330a34 34 0 0 1 64-14 26 26 0 0 1 44 20 22 22 0 0 1-4 44H486a26 26 0 0 1-16-50z" />
        <path d="M640 430a26 26 0 0 1 48-10 20 20 0 0 1 34 16 16 16 0 0 1-2 32H652a20 20 0 0 1-12-38z" />
      </g>

      {/* City in the distance */}
      <g fill="#b9cdf3">
        <rect x="300" y="470" width="70" height="230" rx="4" />
        <rect x="380" y="420" width="56" height="280" rx="4" />
        <rect x="446" y="500" width="80" height="200" rx="4" />
        <rect x="536" y="450" width="52" height="250" rx="4" />
        <rect x="598" y="520" width="90" height="180" rx="4" />
        <rect x="698" y="470" width="60" height="230" rx="4" />
      </g>
      <g fill="#dbe6fb">
        {[0, 1, 2, 3, 4, 5].map((row) =>
          [392, 412].map((x) => <rect key={`${row}-${x}`} x={x} y={440 + row * 36} width="12" height="18" rx="2" />),
        )}
        {[0, 1, 2, 3].map((row) =>
          [548, 566].map((x) => <rect key={`b${row}-${x}`} x={x} y={472 + row * 40} width="10" height="18" rx="2" />),
        )}
      </g>

      {/* Hills and trees */}
      <path d="M0 720 C160 640 300 660 420 700 S680 660 800 690 V1000 H0z" fill="#cde9d8" />
      <path d="M0 760 C180 700 340 720 480 750 S700 720 800 740 V1000 H0z" fill="#b4ddc4" />
      {[
        [250, 700],
        [330, 712],
        [720, 705],
      ].map(([x, y]) => (
        <g key={x}>
          <rect x={x - 4} y={y} width="8" height="34" rx="3" fill="#6b8f7a" />
          <circle cx={x} cy={y - 8} r="26" fill="#7fc49b" />
          <circle cx={x + 12} cy={y + 2} r="18" fill="#6db68c" />
        </g>
      ))}

      {/* The corner store */}
      <g transform="translate(-30 0)">
        <rect x="560" y="620" width="200" height="170" rx="6" fill="#fff7ec" />
        <rect x="560" y="610" width="200" height="22" rx="4" fill="#e3683f" />
        <g>
          {[0, 1, 2, 3, 4, 5, 6, 7].map((index) => (
            <path
              key={index}
              d={`M${560 + index * 25} 632 h25 v22 a12.5 12.5 0 0 1 -25 0z`}
              fill={index % 2 === 0 ? '#e3683f' : '#ffffff'}
            />
          ))}
        </g>
        <rect x="582" y="682" width="70" height="56" rx="4" fill="url(#ts-glass)" />
        <rect x="672" y="682" width="62" height="108" rx="4" fill="#8a5a3c" />
        <circle cx="722" cy="740" r="3.5" fill="#f5c46a" />
        <text x="660" y="626" textAnchor="middle" fontSize="15" fontWeight="700" fill="#ffffff" fontFamily="Inter, sans-serif">
          {tr('ABARROTES', 'GROCERIES')}
        </text>
        <rect x="590" y="742" width="54" height="10" rx="2" fill="#c9a27a" />
        <rect x="594" y="728" width="14" height="14" rx="2" fill="#f2b84b" />
        <rect x="612" y="724" width="12" height="18" rx="2" fill="#e05252" />
        <rect x="628" y="730" width="12" height="12" rx="2" fill="#5aa469" />
      </g>

      {/* Road */}
      <rect x="0" y="800" width="800" height="200" fill="#4a5568" />
      <rect x="0" y="800" width="800" height="10" fill="#94a3b8" />
      {[0, 1, 2, 3, 4, 5, 6].map((index) => (
        <rect key={index} x={20 + index * 120} y="896" width="70" height="8" rx="4" fill="#f8fafc" opacity="0.85" />
      ))}

      {/* The day's route, with its stops */}
      <path
        d="M120 650 C200 560 300 600 360 540 S470 470 520 520 S580 560 630 560"
        fill="none"
        stroke="#1a56db"
        strokeWidth="5"
        strokeLinecap="round"
        strokeDasharray="2 14"
      />
      {[
        [120, 650, '1'],
        [360, 540, '2'],
        [520, 520, '3'],
      ].map(([x, y, label]) => (
        <g key={label as string} transform={`translate(${x} ${y})`}>
          <path d="M0 0c-14-18-22-28-22-40a22 22 0 0 1 44 0c0 12-8 22-22 40z" fill="#1a56db" />
          <circle cy="-40" r="11" fill="#ffffff" />
          <text y="-35" textAnchor="middle" fontSize="14" fontWeight="700" fill="#1a56db" fontFamily="Inter, sans-serif">
            {label}
          </text>
        </g>
      ))}
      <g transform="translate(630 560)">
        <path d="M0 0c-16-20-26-32-26-46a26 26 0 0 1 52 0c0 14-10 26-26 46z" fill="#16a34a" />
        <path d="M-10 -46l7 7 13-14" fill="none" stroke="#ffffff" strokeWidth="4.5" strokeLinecap="round" strokeLinejoin="round" />
      </g>

      {/* The truck */}
      <g transform="translate(150 640)">
        <ellipse cx="200" cy="226" rx="230" ry="12" fill="#1f2937" opacity="0.25" />
        {/* Cargo box */}
        <rect x="0" y="40" width="280" height="160" rx="10" fill="#ffffff" />
        <rect x="0" y="40" width="280" height="160" rx="10" fill="none" stroke="#dbe3f0" strokeWidth="3" />
        <rect x="0" y="150" width="280" height="14" fill="#1a56db" />
        <rect x="0" y="168" width="280" height="6" fill="#7aa5ff" />
        <g transform="translate(62 70)">
          <rect width="58" height="58" rx="14" fill="#1a56db" />
          <path d="M29 12c-9 0-16 7-16 16 0 11 16 26 16 26s16-15 16-26c0-9-7-16-16-16z" fill="#ffffff" />
          <circle cx="29" cy="28" r="6" fill="#1a56db" />
        </g>
        <text x="136" y="96" fontSize="26" fontWeight="800" fill="#0b1d3a" fontFamily="Inter, sans-serif">
          {tr('Reparto', 'Delivery')}
        </text>
        <text x="136" y="122" fontSize="16" fontWeight="600" fill="#5f6b7d" fontFamily="Inter, sans-serif">
          {tr('a tiempo, cada día', 'on time, every day')}
        </text>
        {/* Cab */}
        <path d="M284 80h70c14 0 24 6 31 18l28 46c4 7 6 14 6 22v24c0 6-4 10-10 10H284z" fill="url(#ts-cab)" />
        <path d="M300 96h50c8 0 13 3 17 10l20 34h-87z" fill="url(#ts-glass)" />
        <rect x="300" y="152" width="22" height="6" rx="3" fill="#0f3fae" />
        <rect x="400" y="172" width="20" height="12" rx="3" fill="#ffd27a" />
        <rect x="270" y="196" width="160" height="10" rx="5" fill="#1f2937" />
        {/* Wheels */}
        {[70, 220, 360].map((x) => (
          <g key={x} transform={`translate(${x} 206)`}>
            <circle r="30" fill="#1f2937" />
            <circle r="14" fill="#cbd5e1" />
            <circle r="5" fill="#64748b" />
          </g>
        ))}
        {/* Boxes waiting at the back */}
        <g transform="translate(-70 150)">
          <rect width="46" height="46" rx="4" fill="#d9a066" />
          <rect x="19" width="8" height="46" fill="#c08550" />
          <rect x="6" y="-38" width="38" height="38" rx="4" fill="#e3b27c" />
          <rect x="21" y="-38" width="7" height="38" fill="#c08550" />
        </g>
      </g>
    </svg>
  )
}
