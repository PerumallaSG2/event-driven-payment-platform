import react from '@vitejs/plugin-react';
import { defineConfig } from 'vite';

// Relative paths, so the build works at any address, GitHub Pages included.
export default defineConfig({ base: './', plugins: [react()], build: { target: 'es2022' } });
