import type { Config } from 'tailwindcss';

export default {
  content: ['./index.html', './src/**/*.{ts,tsx}'],
  darkMode: 'class',
  theme: {
    extend: {
      fontFamily: {
        sans: ['Inter', 'system-ui', '-apple-system', 'sans-serif'],
        mono: ['"JetBrains Mono"', 'ui-monospace', 'SFMono-Regular', 'monospace'],
      },
      colors: {
        paper: {
          DEFAULT: '#F7F6F2',
          subtle: '#EFECE6',
          border: '#D6D9E0',
          hairline: '#E4E6EC',
          ink: '#111827',
          muted: '#4B5563',
        },
        charcoal: {
          DEFAULT: '#141518',
          surface: '#1C1E22',
          elevated: '#24272C',
          border: '#2F333A',
          ink: '#ECEEF2',
          muted: '#9CA3AF',
        },
        ledger: {
          DEFAULT: '#166534',
          hover: '#14532D',
          active: '#0F3F22',
          soft: '#ECFDF3',
          darkAccent: '#1B6E3E',
        },
      },
    },
  },
  plugins: [],
} satisfies Config;
