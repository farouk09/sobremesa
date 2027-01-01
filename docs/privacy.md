# Privacy

- **Sound** is analysed in memory and thrown away. It is never written to a file. With the engines of the phone it is never sent either.
- **Conversations and summaries** stay in memory and disappear when the app closes. They are never written to disk.
- **What is saved on the phone:** your settings (with your first name, and the keys of the Internet services if you give any), your notebook, and the dictionary words the app already showed you. Android's cloud backup is switched off for this app.
- **Network:** the app downloads its models once from Hugging Face. After that it works offline.
- **The Internet engine is off by default.** If you turn it on, the sound and your first name go to AssemblyAI, on its European servers, for as long as you listen. The text then goes to the service that writes the summaries: Cloudflare, Groq or Google Gemini, and to another of them if the first does not answer and you gave its key. Tell the people around you.
- **A free AssemblyAI account lets AssemblyAI train its models on the sound**, and only a paid account can refuse. Cloudflare says it does not train on what you send. Read the terms of each service before you use it at a table.
- No account, no analytics, no ads.

## The people at the table

Recording or transcribing people without telling them is illegal in many countries. Put the phone in plain sight, say what it does, and stop if someone minds.
