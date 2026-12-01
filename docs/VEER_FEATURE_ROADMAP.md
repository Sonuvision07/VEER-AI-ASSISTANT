# VEER Feature Script (one by one)

Har baar sirf ek feature. Rule: code → test → pull request → phone par check → merge → "next".

| # | Feature | Kya karega | Status |
|---|---------|------------|--------|
| 1 | Offline instant answers | Time, date, din aur hisaab bina internet / API key | In review |
| 2 | Idea box | "idea: ..." bol kar save, list aur delete | In review |
| 3 | Alarm aur timer | "7 baje alarm lagao", "10 minute ka timer" (approval ke saath) | In review |
| 4 | Torch aur phone status | Torch on/off, battery kitni hai | Planned |
| 5 | To-do list | Kaam add karna, poora mark karna | Planned |
| 6 | Daily briefing | Date, to-do, calendar aur zaroori mail ek saath | Planned |
| 7 | YouTube script helper | Topic se title, script aur description draft | Planned |
| 8 | WhatsApp draft | Message likhna; bhejna user khud karega | Planned |

## Har feature ki shart

- Phone par kuch badalne ya bahar bhejne wala kaam user ki permission ke bina nahi hoga.
- Jo kaam hua nahi, VEER use "ho gaya" nahi bolega.
- Naye logic ke unit tests honge aur Android CI pass hoga.

## Feature 1: phone par check

- "time kya hua hai"
- "aaj ki date kya hai"
- "aaj kaun sa din hai"
- "25 into 4"
- "500 ka 18%"
- "(1200 + 300) / 5"

Airplane mode mein type karke bhi jawab aana chahiye. Voice input ke liye phone ki speech service ko internet chahiye ho sakta hai.

## Feature 2: phone par check

- "idea: cooking channel shuru karna"
- "idea save karo subah ki routine par video"
- "mere ideas dikhao"
- "idea 1 delete karo"
- App band karke dobara kholein; ideas wahi rehne chahiye.

## Feature 3: phone par check

- "10 minute ka timer lagao" → ALLOW dabayein → Clock app mein timer dekhein
- "subah 7 baje alarm lagao" → ALLOW → Clock app mein alarm dekhein
- "shaam 6:30 baje alarm lagao"
- "7 baje alarm lagao" → VEER subah/shaam poochega
- CANCEL dabane par kuch set nahi hona chahiye

Abhi nahi: tareekh wala ya repeat alarm, aur alarm/timer band karna.

## Offline app kholna: phone par check

- "YouTube kholo" → APPROVE → YouTube khulega (AI key ki zarurat nahi)
- "camera kholo", "calculator kholo", "whatsapp kholo"
- CANCEL dabane par kuch nahi khulna chahiye
