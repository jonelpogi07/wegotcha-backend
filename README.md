# wegotcha-backend

`DataSeeder` only runs with the `dev` profile, and only when `app.seed.admin-email` and `app.seed.admin-password` are set. Nothing is seeded in production. No QA/demo accounts (`qa.client.*` / `qa.gigster.*`) are seeded.

Voice transcript AI polishing is optional. Configure `AI_POLISH_URL` with an OpenAI-compatible chat-completions URL, and set `AI_POLISH_API_KEY` and `AI_POLISH_MODEL`. If the URL or key is unset, the endpoint returns the locally cleaned text unchanged.
