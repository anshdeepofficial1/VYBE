import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync,existsSync} from 'node:fs';
const read=name=>readFileSync('build/'+name,'utf8');
test('VYBE production homepage uses real app branding and sections',()=>{
 const html=read('index.html');
 for(const s of ['Your music,','Download APK','Everything you need to listen','Designed with care','Always getting better','Common questions','vybetune.vercel.app'])assert.ok(html.includes(s),s);
 for(const s of ['plezy.app','edde746/plezy','Dolby Vision','App Store','Plex &amp; Jellyfin'])assert.ok(!html.includes(s),s);
 for(const shot of ['home','library','search','player','lyrics','playlist','queue'])assert.ok(existsSync('src/lib/assets/screenshots/vybe-'+shot+'.jpg'));
 assert.ok(html.includes('VYBE-2.0.2-githubRelease.apk'));
});
test('All original public routes and Android links are present',()=>{
 for(const page of ['404','about','contact','countdown','changelog','features','help','download','play','privacy','terms'])assert.ok(existsSync('build/'+page+'.html'),page);
 assert.equal(JSON.parse(read('.well-known/assetlinks.json'))[0].target.package_name,'com.vybe.musicplayer');
 assert.ok(read('auth/spotify/callback.html').includes('vybe://spotify-callback'));
 assert.ok(existsSync('api/install.js')&&existsSync('api/stats.js'));
});
