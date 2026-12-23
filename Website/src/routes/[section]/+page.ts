import type { EntryGenerator, PageLoad } from './$types';
const sections = ['privacy','terms','about','contact','features','download','help','changelog','countdown','play','404'] as const;
export const entries: EntryGenerator = () => sections.map(section => ({section}));
export const load: PageLoad = ({params}) => ({section:params.section});
