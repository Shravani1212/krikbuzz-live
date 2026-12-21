/** @type {import('tailwindcss').Config} */
export default {
  content: ['./index.html', './src/**/*.{ts,tsx}'],
  theme: {
    extend: {
      colors: {
        pitch: {
          950: '#070D0B',
          900: '#0B1512',
          800: '#12211C',
          700: '#1A2F28',
        },
        cricket: {
          400: '#34D399',
          500: '#10B981',
          600: '#059669',
        },
        amberaccent: {
          400: '#FBBF24',
          500: '#F59E0B',
        },
      },
      keyframes: {
        ballIn: {
          '0%': { opacity: '0', transform: 'translateY(-8px) scale(0.98)' },
          '100%': { opacity: '1', transform: 'translateY(0) scale(1)' },
        },
        boundaryGlow: {
          '0%': { boxShadow: '0 0 0 0 rgba(245, 158, 11, 0.55)' },
          '100%': { boxShadow: '0 0 0 12px rgba(245, 158, 11, 0)' },
        },
        wicketFlash: {
          '0%, 100%': { backgroundColor: 'rgba(18, 33, 28, 0.95)' },
          '25%, 65%': { backgroundColor: 'rgba(185, 28, 28, 0.45)' },
        },
      },
      animation: {
        ballIn: 'ballIn 260ms ease-out',
        boundaryGlow: 'boundaryGlow 700ms ease-out',
        wicketFlash: 'wicketFlash 700ms ease-out',
      },
    },
  },
  plugins: [],
};
