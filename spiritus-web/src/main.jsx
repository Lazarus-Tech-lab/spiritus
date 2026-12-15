import React from 'react';
import { createRoot } from 'react-dom/client';
import App from './App.jsx';
import './styles.css';

// Без React.StrictMode: dev-режим дважды монтирует эффекты, а /api/auth/refresh
// ротирует refresh-токен — повторный параллельный refresh бэк считает reuse
// и отзывает все токены пользователя.
createRoot(document.getElementById('root')).render(<App />);
