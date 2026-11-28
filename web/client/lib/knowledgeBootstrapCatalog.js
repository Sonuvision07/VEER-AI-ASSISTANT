export const KNOWLEDGE_PACKS = Object.freeze({
  foundation: Object.freeze([
    "General science: scientific method, evidence and critical thinking",
    "Basic mathematics: arithmetic, percentages, ratios and averages",
    "Physics fundamentals: force, energy, motion and electricity",
    "Chemistry fundamentals: atoms, molecules, reactions and safety",
    "Biology fundamentals: cells, human body systems and ecosystems",
    "World geography: continents, climate, maps and time zones",
    "World history: major eras and historical source evaluation",
    "English grammar, vocabulary and clear writing",
    "Hindi grammar, vocabulary and clear writing",
    "Hindi-English translation and bilingual communication",
    "Logical reasoning: patterns, deduction and common fallacies",
    "Digital literacy: internet, browsers, search and online safety",
    "Computer fundamentals: hardware, operating systems and files",
    "Cybersecurity basics: passwords, phishing, updates and backups",
    "Personal productivity: planning, prioritization and habits",
    "Communication skills: listening, clarity and conflict resolution",
    "Research skills: source quality, citations and fact checking",
    "Environmental basics: climate, energy and sustainability",
  ]),
  india: Object.freeze([
    "India government structure: central, state and local responsibilities",
    "India Constitution: fundamental rights and duties overview",
    "India public digital services: safe use of official portals",
    "Aadhaar services: official processes and privacy precautions",
    "PAN and income tax basics for individuals in India",
    "Indian banking basics: accounts, UPI, NEFT, RTGS and IMPS",
    "RBI consumer awareness: safe banking and complaint channels",
    "India employment basics: payslips, PF, ESI and workplace records",
    "India road safety rules and responsible driving basics",
    "Indian railway services: official ticketing and passenger information",
    "Consumer rights in India: warranties, refunds and grievance channels",
    "India emergency services and official public safety contacts",
  ]),
  technology: Object.freeze([
    "Android fundamentals: settings, permissions, storage and troubleshooting",
    "Windows fundamentals: files, settings, updates and troubleshooting",
    "Programming fundamentals: variables, conditions, loops and functions",
    "JavaScript fundamentals for beginners",
    "Kotlin fundamentals for Android development",
    "Python fundamentals for automation and data tasks",
    "Git and GitHub fundamentals: commits, branches and pull requests",
    "APIs fundamentals: HTTP, JSON, authentication and rate limits",
    "Databases fundamentals: SQL, tables, indexes and backups",
    "Cloud hosting fundamentals: deployments, logs and environment variables",
    "AI fundamentals: language models, tokens, context and limitations",
    "Retrieval augmented generation: search, citations and vector retrieval",
    "Prompt injection and untrusted-data security for AI applications",
    "Mobile app privacy: secure storage and permission minimization",
  ]),
  career: Object.freeze([
    "Electrical fundamentals: voltage, current, resistance and Ohm's law",
    "Electrical safety: isolation, earthing, PPE and lockout-tagout",
    "Industrial electrical maintenance: motors, contactors and relays",
    "Electrical protection: MCB, MCCB, fuses and overload relays",
    "Transformers: working principle, ratings and routine checks",
    "Workplace 5S, preventive maintenance and fault reporting",
    "Resume writing and job application fundamentals",
    "Interview preparation: explaining skills and practical experience",
    "Workplace communication, teamwork and professional conduct",
    "Learning plans for technical trades and apprenticeships",
  ]),
  life_skills: Object.freeze([
    "Personal finance basics: budgeting, emergency funds and debt",
    "Investing basics: risk, diversification, fees and long-term horizons",
    "Trading risk management: position sizing and loss limits",
    "Scam awareness: investment fraud, fake jobs and impersonation",
    "Health literacy: evaluating health claims and finding reliable guidance",
    "First aid basics and when to seek emergency medical care",
    "Nutrition fundamentals: balanced diet, hydration and food safety",
    "Mental wellbeing basics: stress skills and when to seek support",
    "YouTube creator basics: copyright, policies and audience trust",
    "Video production basics: scripting, editing and accessible captions",
  ]),
});

export const KNOWLEDGE_PACK_NAMES = Object.freeze(Object.keys(KNOWLEDGE_PACKS));

export function getBootstrapBatch(pack, startIndex = 0, batchSize = 1) {
  if (!Object.hasOwn(KNOWLEDGE_PACKS, pack)) throw new Error("Unknown knowledge pack");
  if (!Number.isInteger(startIndex) || startIndex < 0) throw new Error("start_index must be a non-negative integer");
  if (!Number.isInteger(batchSize) || batchSize !== 1) throw new Error("batch_size must be 1 to keep each provider research job within the serverless execution budget");
  const topics = KNOWLEDGE_PACKS[pack];
  if (startIndex > topics.length) throw new Error("start_index is outside this knowledge pack");
  const selected = topics.slice(startIndex, startIndex + batchSize);
  const nextIndex = startIndex + selected.length;
  return { pack, total: topics.length, start_index: startIndex, next_index: nextIndex, done: nextIndex >= topics.length, topics: selected };
}
