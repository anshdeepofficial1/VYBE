export const faqs = [
  {id:"install",question:"How do I install VYBE?",answer:'Download the official APK from <a href="/download">our download page</a> or <a href="https://github.com/anshdeepofficial1/VYBE/releases/latest">GitHub Releases</a>. Open the file and grant installation permission to your browser or file manager if Android requests it.'},
  {id:"free",question:"Is VYBE free?",answer:"VYBE is an independent, open-source Android music player. Official builds are available free on GitHub."},
  {id:"platform",question:"Which devices are supported?",answer:"VYBE supports Android 8.0 and newer. It is currently an Android app; an iPhone version is not yet available."},
  {id:"account",question:"Do I need an account?",answer:"No mandatory sign-in is required for guest music discovery and playback. Optional account connections enable personalized library features."},
  {id:"offline",question:"Can I listen offline?",answer:"Yes. VYBE includes local music playback and offline downloads, collected in a unified library."},
  {id:"lyrics",question:"How do synced lyrics work?",answer:"VYBE supports timed lyrics through multiple providers, including SimpMusic, KuGou, BetterLyrics and LRCLib. Live lyrics, romanization, and timing controls are available in the player."},
  {id:"audio",question:"Can I customize the sound?",answer:"Use Smart EQ, a 10-band equalizer, ReplayGain and AutoEQ presets to tailor playback."},
  {id:"upgrade",question:"Can I update from an older version?",answer:"VYBE 2.0.x updates install over earlier 2.0.x versions. Upgrading from 0.14.x or earlier requires a fresh installation; back up your data first because older data does not migrate."},
  {id:"support",question:"Where can I report a bug?",answer:'Open a <a href="https://github.com/anshdeepofficial1/VYBE/issues">GitHub issue</a> with the app version, device and steps to reproduce it.'}
];
export const faqSchemaMainEntity = faqs.map(faq => ({"@type":"Question",name:faq.question,acceptedAnswer:{"@type":"Answer",text:faq.answer.replace(/<[^>]*>/g,"")}}));
