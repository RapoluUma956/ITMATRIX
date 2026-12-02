import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import 'eworldes-ui-toolkit-v1.1.0/dist/style.css'
import './global.css'
import App from './App.jsx'

createRoot(document.getElementById('root')).render(
  <StrictMode>
    <App />
  </StrictMode>,
)
