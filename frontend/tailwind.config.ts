import type { Config } from 'tailwindcss';

export default {
  content: ['./index.html', './src/**/*.{ts,tsx}'],
  darkMode: 'class',
  theme: {
    extend: {
      fontFamily: {
        sans: ['"Plus Jakarta Sans"', 'system-ui', '-apple-system', 'sans-serif'],
        mono: ['"JetBrains Mono"', 'ui-monospace', 'SFMono-Regular', 'monospace'],
      },
      colors: {
        canvas: {
          light: '#F8FAFC',
          dark: '#060B14',
        },
        surface: {
          light: '#FFFFFF',
          dark: '#0C1424',
        },
        elevated: {
          light: '#F1F5F9',
          dark: '#131E33',
        },
        accent: {
          DEFAULT: '#10B981',
          teal: '#14B8A6',
          deep: '#059669',
        },
      },
      boxShadow: {
        glow: '0 0 40px -12px rgba(16, 185, 129, 0.35)',
        glass: '0 10px 35px -15px rgba(2, 6, 23, 0.45)',
      },
    },
  },
  plugins: [],
} satisfies Config;
