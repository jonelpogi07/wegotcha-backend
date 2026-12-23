# wegotcha-backend

No accounts are seeded in any environment. To make an admin, register a normal account, then set its role to ADMIN in the database.

Voice transcript AI polishing is optional. Configure `AI_POLISH_URL` with an OpenAI-compatible chat-completions URL, and set `AI_POLISH_API_KEY` and `AI_POLISH_MODEL`. If the URL or key is unset, the endpoint returns the locally cleaned text unchanged.
