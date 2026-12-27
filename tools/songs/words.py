"""words.py : the words and the style of ClipVerse's own sung songs (own words, no famous line, no singer's name) -> ci/songs/<name>.json and roman.json for the cards"""
import json
S = [
 # id, title, language, bpm, key, seconds, c1, c2, group, emoji, caption, native words, roman words
 ('hamare-ho', 'Hamare Ho', 'hi', 84, 'F major', 50, '#5B6BE8', '#C46BD8', 'Romantic', '🌙',
  'Soft Hindi lo-fi love song, intimate sweet female lead vocal close to the microphone, mellow electric piano, nylon guitar, vinyl warmth, slow relaxed hip hop drums, deep round bass, dreamy pads, catchy tender chorus, clean modern production',
  '''[Intro - soft electric piano]

[Verse]
चाँद गवाह है, रात गवाह
तू है मेरी हर एक दुआ
धीमे धीमे बात चली
तेरी गली तक रात चली

[Chorus]
तुम जो हमारे, हमारे हो
जैसे लहर के किनारे हो
तुम जो हमारे, हमारे हो
मेरे ही चाँद सितारे हो''',
  ['Chaand gawah hai, raat gawah', 'Tu hai meri har ek dua', 'Dheeme dheeme baat chali', 'Teri gali tak raat chali', '', '*Tum jo hamare, hamare ho', '*Jaise lehar ke kinare ho', '*Tum jo hamare, hamare ho', '*Mere hi chaand sitare ho']),
 ('tu-nahi', 'Tu Nahi', 'hi', 76, 'C minor', 54, '#33466B', '#7A4B78', 'Sad', '💔',
  'Heartbreaking Hindi film-style sad song, emotional raw male lead vocal with long held notes, grand piano, slow deep drums entering in the chorus, crying violin and strings, wide powerful chorus, modern polished studio production',
  '''[Intro - sad piano]

[Verse]
खाली है कमरा, चुप है घड़ी
याद तेरी दहलीज़ पे खड़ी
आईना पूछे रोज़ मुझे
कौन चुरा ले गया हँसी

[Chorus]
तू नहीं तो कुछ भी नहीं
मेरी सुबह में धूप नहीं
तू नहीं तो कुछ भी नहीं
मैं हूँ मगर मैं मैं ही नहीं''',
  ['Khaali hai kamra, chup hai ghari', 'Yaad teri dehleez pe khari', 'Aaina pooche roz mujhe', 'Kaun chura le gaya hansi', '', '*Tu nahi to kuch bhi nahi', '*Meri subah mein dhoop nahi', '*Tu nahi to kuch bhi nahi', '*Main hoon magar main main hi nahi']),
 ('shor-macha', 'Shor Macha', 'hi', 122, 'G minor', 42, '#7A2BE0', '#FF3D81', 'Party', '🪩',
  'Hindi dance party anthem, energetic male and female lead vocals, big club kick, dhol fills, claps, bright brass stabs, bouncing synth bass, crowd shouts, explosive catchy chorus, loud polished modern dance mix',
  '''[Intro - club beat and dhol]

[Verse]
बत्ती जली है, फ़र्श हिला
आज नया हर यार मिला
घड़ी उतारो, फ़िक्र भुलाओ
हाथ उठा के साथ में गाओ

[Chorus]
शोर मचा दे, शोर मचा
रात को आज तू भोर बना
शोर मचा दे, शोर मचा
पैरों को अपने मोर बना''',
  ['Batti jali hai, farsh hila', 'Aaj naya har yaar mila', 'Ghari utaaro, fikr bhulao', 'Haath utha ke saath mein gao', '', '*Shor macha de, shor macha', '*Raat ko aaj tu bhor bana', '*Shor macha de, shor macha', '*Pairon ko apne mor bana']),
 ('mehndi-rachi', 'Mehndi Rachi', 'hi', 100, 'D major', 46, '#2E9E5B', '#F2B705', 'Wedding', '🌿',
  'Joyful South Asian wedding mehndi song, bright female lead vocal with a group of women answering, dholak groove, hand claps, harmonium, shehnai flourishes, small bells, warm bass, festive singable chorus, clean polished production',
  '''[Intro - dholak and claps]

[Verse]
हाथों में मेहंदी, आँख में काजल
घर पे हमारे ख़ुशियों का बादल
सखियाँ बुलाओ, ढोलक बजाओ
आज की शाम को दुल्हन बनाओ

[Chorus]
मेहंदी रची रे, मेहंदी रची
सारी हवेली आज सजी
मेहंदी रची रे, मेहंदी रची
घर में हमारे धूम मची''',
  ['Haathon mein mehndi, aankh mein kajal', 'Ghar pe hamare khushiyon ka baadal', 'Sakhiyan bulao, dholak bajao', 'Aaj ki shaam ko dulhan banao', '', '*Mehndi rachi re, mehndi rachi', '*Saari haveli aaj saji', '*Mehndi rachi re, mehndi rachi', '*Ghar mein hamare dhoom machi']),
 ('apna-rasta', 'Apna Rasta', 'hi', 90, 'E minor', 44, '#1E1E28', '#C0392B', 'Attitude', '😎',
  'Hard Hindi hip hop track, confident male rapper with tight rhythmic flow and a sung hook, heavy 808 bass, sharp trap drums, dark plucked strings riff, tabla rolls, cinematic hits, bold attitude, loud modern mix',
  '''[Intro - dark strings]

[Verse - rap]
छोटा सा शहर था, सपना बड़ा
गिरा सौ बार मैं, फिर भी खड़ा
लोगों ने बोला ये होगा नहीं
मैंने भी बोला कि रुक जा अभी

[Chorus]
अपना रस्ता, अपनी चाल
अपने दम पे करूँ कमाल
अपना रस्ता, अपनी चाल
दुनिया पूछे मेरा हाल''',
  ['Chota sa shehr tha, sapna bara', 'Gira sau baar main, phir bhi khara', 'Logon ne bola ye hoga nahi', 'Maine bhi bola ke ruk ja abhi', '', '*Apna rasta, apni chaal', '*Apne dam pe karoon kamaal', '*Apna rasta, apni chaal', '*Duniya pooche mera haal']),
 ('yaar-mere', 'Yaar Mere', 'hi', 104, 'G major', 46, '#F28C28', '#2E86C1', 'Friends', '🤝',
  'Happy Hindi friendship song, warm friendly male lead vocal with friends singing along in the chorus, strummed acoustic guitar, light drums, claps, whistle melody, bass guitar, road trip mood, catchy sing-along chorus, clean pop production',
  '''[Intro - acoustic guitar and whistle]

[Verse]
चार थे कप और एक थी चाय
टूटी सी बाइक पे घूम के आए
जेब थी खाली, दिल था अमीर
यारी हमारी हाथ की लकीर

[Chorus]
यार मेरे, तू साथ रहे
धूप हो या बरसात रहे
यार मेरे, तू साथ रहे
हाथ में तेरा हाथ रहे''',
  ['Chaar thay cup aur ek thi chai', 'Tooti si bike pe ghoom ke aaye', 'Jeb thi khaali, dil tha ameer', 'Yaari hamari haath ki lakeer', '', '*Yaar mere, tu saath rahe', '*Dhoop ho ya barsaat rahe', '*Yaar mere, tu saath rahe', '*Haath mein tera haath rahe']),
 ('maa', 'Maa', 'hi', 80, 'C major', 52, '#E8A0A8', '#8E5BD8', 'Family', '🤍',
  'Gentle Hindi song for a mother, tender warm male lead vocal, soft piano, acoustic guitar, bansuri flute, light strings, slow heartfelt melody, emotional comforting chorus, natural clean studio production',
  '''[Intro - piano and bansuri]

[Verse]
तेरे हाथ की रोटी जैसा
स्वाद कहीं ना पाया वैसा
थक के जब भी घर मैं आऊँ
गोद में तेरी सो मैं जाऊँ

[Chorus]
माँ, तेरी दुआ है साथ मेरे
रौशन हुए दिन रात मेरे
माँ, तेरी दुआ है साथ मेरे
रौशन हुए दिन रात मेरे''',
  ['Tere haath ki roti jaisa', 'Swaad kahin na paaya waisa', 'Thak ke jab bhi ghar main aaoon', 'God mein teri so main jaaoon', '', '*Maa, teri dua hai saath mere', '*Roshan hue din raat mere', '*Maa, teri dua hai saath mere', '*Roshan hue din raat mere']),
 ('hauli-hauli', 'Hauli Hauli', 'pa', 92, 'A minor', 48, '#E0567A', '#F0A04B', 'Romantic', '🌹',
  'Romantic Punjabi pop song, sweet expressive female lead vocal with soft folk ornaments, acoustic guitar, light dholak and modern drums, warm bass, tumbi touches, smooth strings, catchy gentle chorus, polished studio production',
  '''[Intro - guitar and tumbi]

[Verse]
ਅੱਖ ਤੇਰੀ ਨੇ ਗੱਲ ਕੀ ਆਖੀ
ਨੀਂਦਰ ਮੇਰੀ ਲੁੱਟ ਲਈ ਰਾਤੀਂ
ਖੂਹ ਦੇ ਕੰਢੇ ਠੰਢੀ ਛਾਂ
ਬੁੱਲ੍ਹਾਂ ਉੱਤੇ ਤੇਰਾ ਨਾਂ

[Chorus]
ਸੋਹਣਿਆ ਵੇ ਹੌਲੀ ਹੌਲੀ
ਦਿਲ ਮੇਰੇ ਦਾ ਬੂਹਾ ਖੋਲ੍ਹੀਂ
ਸੋਹਣਿਆ ਵੇ ਹੌਲੀ ਹੌਲੀ
ਮੇਰੇ ਨਾਲ ਪੰਜਾਬੀ ਬੋਲੀਂ''',
  ['Akh teri ne gall ki aakhi', 'Neendar meri lutt lai raati', 'Khooh de kandhe thandi chhaan', 'Bullaan utte tera naan', '', '*Sohneya ve hauli hauli', '*Dil mere da booha kholi', '*Sohneya ve hauli hauli', '*Mere naal Punjabi boli']),
 ('pair-na-rukde', 'Pair Na Rukde', 'pa', 108, 'E minor', 44, '#D9480F', '#F2C230', 'Dhol', '🕺',
  'Loud Punjabi bhangra party song, strong joyful male lead vocal, huge dhol drums, tumbi riff, algoza flute, group shouts of hey and balle, deep modern bass, clap breaks, very catchy dance chorus, polished club mix',
  '''[Intro - dhol and tumbi]

[Verse]
ਸ਼ਹਿਰ ਤੇਰੇ ਵਿੱਚ ਆਇਆ ਮੇਲਾ
ਛੱਡ ਦੇ ਸਾਰਾ ਕੰਮ ਝਮੇਲਾ
ਬੰਨ੍ਹ ਕੇ ਪੱਗਾਂ ਯਾਰ ਨੇ ਆਏ
ਨੱਚਣ ਨੂੰ ਤਿਆਰ ਨੇ ਆਏ

[Chorus]
ਪੈਰ ਨਾ ਰੁਕਦੇ, ਪੈਰ ਨਾ ਰੁਕਦੇ
ਢੋਲ ਵੱਜੇ ਤਾਂ ਪੈਰ ਨਾ ਰੁਕਦੇ
ਅੱਧੀ ਰਾਤੀਂ ਤਾਰੇ ਝੁਕਦੇ
ਢੋਲ ਵੱਜੇ ਤਾਂ ਪੈਰ ਨਾ ਰੁਕਦੇ''',
  ['Shehr tere vich aaya mela', 'Chhad de saara kamm jhamela', 'Bannh ke paggaan yaar ne aaye', 'Nachchan nu tayyar ne aaye', '', '*Pair na rukde, pair na rukde', '*Dhol vajje taan pair na rukde', '*Addhi raati taare jhukde', '*Dhol vajje taan pair na rukde']),
 ('ishq-da-rang', 'Ishq Da Rang', 'pa', 88, 'D minor', 50, '#7B1E3A', '#D98E04', 'Sufi', '🔥',
  'Soulful Punjabi folk fusion song, powerful high male lead vocal with rich ornaments, harmonium, tabla and dholak groove, hand claps, group voices answering in the chorus, electric guitar swells, deep bass, passionate uplifting mood, polished studio production',
  '''[Intro - harmonium]

[Verse]
ਰੰਗ ਬਥੇਰੇ ਵੇਖੇ ਜੱਗ ਦੇ
ਕੱਚੇ ਸਾਰੇ ਮੈਨੂੰ ਲੱਗਦੇ
ਪੁੱਛ ਲੈ ਭਾਵੇਂ ਹੀਰ ਦੇ ਕੋਲੋਂ
ਪੁੱਛ ਲੈ ਭਾਵੇਂ ਰਾਂਝੇ ਕੋਲੋਂ

[Chorus]
ਇਸ਼ਕ ਦਾ ਰੰਗ ਚੜ੍ਹਿਆ ਵੇ
ਮੈਂ ਤੇਰੇ ਬੂਹੇ ਖੜ੍ਹਿਆ ਵੇ
ਇਸ਼ਕ ਦਾ ਰੰਗ ਚੜ੍ਹਿਆ ਵੇ
ਨਾਂ ਤੇਰਾ ਦਿਲ ਤੇ ਪੜ੍ਹਿਆ ਵੇ''',
  ['Rang bathere vekhe jagg de', 'Kachche saare mainu lagde', 'Puchh lai bhaavein Heer de kolon', 'Puchh lai bhaavein Ranjhe kolon', '', '*Ishq da rang charheya ve', '*Main tere boohe kharheya ve', '*Ishq da rang charheya ve', '*Naan tera dil te parheya ve']),
]
T = [('try_romantic', 'O Re Sanam', '#C2185B', '#F29A4A', ['Chhat pe rakhi hai chai ki pyaali', 'Tere bina hai shaam ye khaali', 'Bheegi hawa ne naam liya hai', 'Maine bhi dil ko thaam liya hai', '', '*O re sanam, laut ke aa ja', '*Sooni gali mein deep jala ja', '*O re sanam, laut ke aa ja', '*Meri kahani poori suna ja']),
     ('try_dhol', 'Dhol Bulave', '#E4572E', '#F2B705', ['Dhol vajjeya vehre saade', 'Yaar khalote khabbe sajje', 'Raat lammi ae gall nikki ae', 'Khushi saadi sab ton mitthi ae', '', '*Nachcho nachcho yaaro saare', '*Ajj zameen te aaye taare', '*Nachcho nachcho yaaro saare', '*Dhol bulaave vaajaan maare'])]
json.dump([dict(id=s[0], language=s[2], bpm=s[3], key=s[4], seconds=s[5], caption=s[10], lyrics=s[11]) for s in S], open('/home/claude/song/ci/songs/more.json', 'w'), ensure_ascii=False, indent=1)
if __name__ == '__main__':
    for s in S: n = [l for l in s[11].split('\n') if l and l[0] != '[']; r = [l for l in s[12] if l]; assert len(n) == len(r) == 8, s[0]
    print(len(S), 'songs,', sum(s[5] for s in S), 's')
