# AgroPlan project instructions

- Language and direction: Arabic is the primary UI language. Keep every screen, dialog, control, and reading order correctly right-to-left; preserve the existing English option.
- Design system: use modern, calm, uncluttered Material 3 with an agricultural green and earth palette, clear Arabic typography, generous spacing, and short self-explanatory labels.
- Target context: design for Egyptian farmers, especially clay soil and Nile water in Al-Sharqia / 10th of Ramadan conditions, local winter and summer crops, and citrus and banana trees. Treat advice as guidance, avoid inventing pesticide rates or mixes, and defer to the product label and a local agronomist.
- AI providers: use Gemini (`gemini-2.5-flash` and `gemini-2.5-flash-lite`) and OpenRouter models whose IDs end in `:free`, with automatic fallback between providers. Never use retired GitHub Models.
- Offline-first resilience: search learned cases first, then the bundled `app/src/main/assets/diseases_db.json` library whenever AI is unavailable.
- Keep local farm data resilient: do not silently replace a user's plan or treatment; retain a recoverable backup and ask for confirmation before applying proposed treatment changes.
