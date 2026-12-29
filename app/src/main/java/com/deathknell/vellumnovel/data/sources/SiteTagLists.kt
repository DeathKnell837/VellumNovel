package com.deathknell.vellumnovel.data.sources

/** The sites' own genre and tag ids, copied from their search forms. Written as Name=id. */
internal object SiteTagLists {
    const val SCRIBBLE_HUB_GENRES: String =
        "Action=9;Adult=902;Adventure=8;Boys Love=891;Comedy=7;Drama=903;Ecchi=904;Fanfiction=38;Fantasy=19;" +
        "Gender Bender=905;Girls Love=892;Harem=1015;Historical=21;Horror=22;Isekai=37;Josei=906;LitRPG=1180;" +
        "Martial Arts=907;Mature=20;Mecha=908;Mystery=909;Psychological=910;Romance=6;School Life=911;Sci-fi=912;" +
        "Seinen=913;Slice of Life=914;Smut=915;Sports=916;Supernatural=5;Tragedy=901"

    const val SCRIBBLE_HUB_TAGS: String =
        "Abandoned Children=119;Ability Steal=120;Absent Parents=121;Abusive Characters=122;Academy=123;" +
        "Accelerated Growth=124;Acting=125;Adopted Children=137;Adopted Protagonist=138;Adultery=139;" +
        "Adventurers=140;Affair=141;Age Progression=142;Age Regression=143;Aggressive Characters=144;Alchemy=145;" +
        "Aliens=146;All-Girls School=147;Alternate World=148;Amnesia=149;Amusement Park=150;Ancient China=152;" +
        "Ancient Times=153;Androgynous Characters=154;Androids=155;Angels=156;Animal Characteristics=157;" +
        "Animal Rearing=158;Anti-Magic=159;Anti-social Protagonist=160;Antihero Protagonist=161;Antique Shop=162;" +
        "Apartment Life=163;Apathetic Protagonist=164;Apocalypse=165;Appearance Changes=166;" +
        "Appearance Different from Actual Age=167;Archery=168;Aristocracy=169;Arms Dealers=170;Army=171;" +
        "Army Building=172;Arranged Marriage=173;Arrogant Characters=174;Artifact Crafting=175;Artifacts=176;" +
        "Artificial Intelligence=177;Artists=178;Assassins=179;Astrologers=180;Autism=181;Automatons=182;" +
        "Average-looking Protagonist=183;Awkward Protagonist=185;Bands=186;Based on a Movie=187;" +
        "Based on a Song=188;Based on a Video Game=190;Based on a Visual Novel=191;Based on an Anime=192;" +
        "Battle Academy=193;Battle Competition=194;BDSM=195;Beast Companions=196;Beastkin=197;Beasts=198;" +
        "Beautiful Couple=199;Beautiful Female Lead=200;Betrayal=202;Bickering Couple=203;Biochip=204;" +
        "Biography=205;Bisexual Protagonist=206;Black Belly=207;Blackmail=208;Blacksmith=209;Blind Dates=210;" +
        "Blind Protagonist=211;Blood Manipulation=212;Bloodlines=213;Body Swap=214;Body Tempering=215;" +
        "Body-double=216;Bodyguards=217;Books=218;Bookworm=219;Boss-Subordinate Relationship=220;" +
        "Boy's Love Subplot=760;Brainwashing=221;Broken Engagement=223;Brother Complex=224;Brotherhood=225;" +
        "Buddhism=226;Bullying=227;Business Management=228;Businessmen=229;Butlers=230;Calm Protagonist=231;" +
        "Cannibalism=232;Card Games=233;Carefree Protagonist=234;Caring Protagonist=235;Cautious Protagonist=236;" +
        "Celebrities=237;Character Growth=238;Charismatic Protagonist=239;Charming Protagonist=240;Chat Rooms=241;" +
        "Cheating=20892;Cheats=242;Chefs=243;Child Abuse=244;Child Protagonist=245;Childcare=246;" +
        "Childhood Friends=247;Childhood Love=248;Childhood Promise=249;Childish Protagonist=250;Chuunibyou=251;" +
        "Clan Building=252;Classic=253;Clever Protagonist=254;Clingy Lover=255;Clones=256;Clubs=257;" +
        "Clumsy Love Interests=258;Co-Workers=259;Cohabitation=260;Cold Love Interests=261;Cold Protagonist=262;" +
        "Collection of Short Stories=263;College/University=264;Coma=265;Comedic Undertone=266;Coming of Age=267;" +
        "Complex Family Relationships=268;Conditional Power=269;Confident Protagonist=270;Confinement=271;" +
        "Conflicting Loyalties=272;Conspiracies=273;Contracts=274;Cooking=275;Corruption=276;Cosmic Wars=277;" +
        "Cosplay=278;Couple Growth=279;Court Official=280;Cousins=281;Cowardly Protagonist=282;Crafting=283;" +
        "Crazy Protagonist=1534;Crime=284;Criminals=285;Cross-dressing=286;Crossover=287;Cruel Characters=288;" +
        "Cryostasis=289;Cultivation=290;Cunning Protagonist=292;Curious Protagonist=293;Curses=294;" +
        "Cute Children=295;Cute Protagonist=296;Cute Story=297;Cyberpunk=960;Dancers=298;Dao Companion=299;" +
        "Dao Comprehension=300;Daoism=301;Dark=302;Dead Protagonist=303;Death=304;Death of Loved Ones=305;" +
        "Debts=306;Delinquents=307;Delusions=308;Demi-Humans=309;Demon Lord=310;Demonic Cultivation Technique=311;" +
        "Demons=312;Dense Protagonist=313;Depictions of Cruelty=314;Depression=315;Destiny=316;Detectives=317;" +
        "Determined Protagonist=318;Devoted Love Interests=319;Different Social Status=320;Disabilities=321;" +
        "Discrimination=322;Disfigurement=323;Dishonest Protagonist=324;Distrustful Protagonist=325;" +
        "Divination=326;Divine Protection=327;Divorce=328;Doctors=329;Dolls/Puppets=330;Domestic Affairs=331;" +
        "Doting Love Interests=332;Doting Older Siblings=333;Doting Parents=334;Dragon Riders=335;" +
        "Dragon Slayers=336;Dragons=337;Dreams=338;Drugs=339;Druids=340;Dungeon Master=341;Dungeons=342;" +
        "Dwarfs=343;Dystopia=344;e-Sports=345;Early Romance=346;Earth Invasion=347;Easy Going Life=348;" +
        "Economics=349;Editors=350;Eidetic Memory=351;Elderly Protagonist=352;Elemental Magic=353;Elves=354;" +
        "Emotionally Weak Protagonist=355;Empires=356;Enemies Become Allies=357;Enemies Become Lovers=358;" +
        "Engagement=359;Engineer=360;Enlightenment=361;Episodic=362;Eunuch=363;European Ambience=364;" +
        "Evil Gods=365;Evil Organizations=366;Evil Protagonist=367;Evil Religions=368;Evolution=369;" +
        "Exhibitionism=370;Exorcism=371;Eye Powers=372;Fairies=373;Fallen Angels=374;Fallen Nobility=375;" +
        "Familial Love=376;Familiars=377;Family=378;Family Business=379;Family Conflict=380;Famous Parents=381;" +
        "Famous Protagonist=382;Fanaticism=383;Fantasy Creatures=385;Fantasy World=386;Farming=387;" +
        "Fast Cultivation=388;Fast Learner=389;Fat Protagonist=390;Fat to Fit=391;Fated Lovers=392;" +
        "Fearless Protagonist=393;Female Master=395;Female Protagonist=396;Female to Male=397;Feng Shui=398;" +
        "Firearms=399;First Love=400;First-time Intercourse=401;Flashbacks=402;Fleet Battles=403;Folklore=404;" +
        "Forced into a Relationship=405;Forced Living Arrangements=406;Forced Marriage=407;" +
        "Forgetful Protagonist=408;Former Hero=409;Fourth Wall=1150;Fox Spirits=410;Friends Become Enemies=411;" +
        "Friendship=412;Fujoshi=413;Futanari=414;Futuristic Setting=415;Galge=416;Gambling=417;Game Elements=418;" +
        "Game Ranking System=419;Gamers=420;Gangs=421;Gate to Another World=422;Genderless Protagonist=423;" +
        "Generals=424;Genetic Modifications=425;Genies=426;Genius Protagonist=427;Ghosts=428;" +
        "Girl's Love Subplot=759;Gladiators=429;Glasses-wearing Love Interests=430;" +
        "Glasses-wearing Protagonist=431;Goblins=432;God Protagonist=433;God-human Relationship=434;Goddesses=435;" +
        "Godly Powers=436;Gods=437;Golems=438;Gore=439;Grave Keepers=440;Grinding=441;Guardian Relationship=442;" +
        "Guilds=443;Gunfighters=444;Hackers=445;Half-human Protagonist=446;Handjob=447;Handsome Male Lead=448;" +
        "Hard-Working Protagonist=449;Harem-seeking Protagonist=450;Harsh Training=451;Hated Protagonist=452;" +
        "Healers=453;Healing=942;Heartwarming=454;Heaven=455;Heavenly Tribulation=456;Hell=457;" +
        "Helpful Protagonist=458;Herbalist=459;Heroes=460;Heterochromia=461;Hidden Abilities=462;" +
        "Hiding True Abilities=463;Hiding True Identity=464;Hikikomori=465;Homunculus=466;Honest Protagonist=467;" +
        "Hospital=468;Hot-blooded Protagonist=469;Human Experimentation=470;Human Weapon=471;" +
        "Human-Nonhuman Relationship=472;Humanoid Protagonist=473;Hunters=474;Hypnotism=475;Identity Crisis=476;" +
        "Imaginary Friend=477;Immortals=478;Imperial Harem=479;Incest=480;Incubus=481;Indecisive Protagonist=482;" +
        "Industrialization=483;Inferiority Complex=484;Inheritance=485;Inscriptions=486;Insects=487;" +
        "Interconnected Storylines=488;Interdimensional Travel=489;Introverted Protagonist=490;Investigations=491;" +
        "Invisibility=492;Jack of All Trades=493;Jealousy=494;Jiangshi=495;Jobless Class=496;Kidnappings=498;" +
        "Kind Love Interests=499;Kingdom Building=500;Kingdoms=501;Knights=502;Kuudere=503;" +
        "Lack of Common Sense=504;Language Barrier=505;Late Romance=506;Lawyers=507;Lazy Protagonist=508;" +
        "Leadership=509;Legends=510;Level System=511;Library=512;Limited Lifespan=513;Living Abroad=514;" +
        "Living Alone=515;Loli=516;Loneliness=517;Loner Protagonist=518;Long Separations=519;" +
        "Long-distance Relationship=520;Lost Civilizations=521;Lottery=522;Love at First Sight=523;" +
        "Love Interest Falls in Love First=524;Love Rivals=525;Love Triangles=526;Lovers Reunited=527;" +
        "Low-key Protagonist=528;Loyal Subordinates=529;Lucky Protagonist=530;Magic=531;Magic Beasts=532;" +
        "Magic Formations=533;Magical Girls=534;Magical Space=535;Magical Technology=536;Maids=537;" +
        "Male Protagonist=538;Male to Female=539;Male Yandere=540;Management=541;Mangaka=542;" +
        "Manipulative Characters=543;Manly Gay Couple=544;Marriage=545;Marriage of Convenience=546;" +
        "Martial Spirits=547;Masochistic Characters=548;Master-Disciple Relationship=549;" +
        "Master-Servant Relationship=550;Masturbation=551;Matriarchy=552;Mature Protagonist=553;" +
        "Medical Knowledge=554;Medieval=555;Mercenaries=556;Merchants=557;Military=558;Mind Break=559;" +
        "Mind Control=560;Misandry=561;Mismatched Couple=562;Misunderstandings=563;MMORPG=564;Mob Protagonist=565;" +
        "Models=566;Modern Day=567;Modern Fantasy=1268;Modern Knowledge=568;Modern Time=1536;Money Grubber=569;" +
        "Monster Girls=570;Monster Society=571;Monster Tamer=572;Monsters=573;Movies=574;Mpreg=575;" +
        "Multiple Identities=576;Multiple Personalities=577;Multiple POV=578;Multiple Protagonists=579;" +
        "Multiple Realms=580;Multiple Reincarnated Individuals=581;Multiple Timelines=582;" +
        "Multiple Transported Individuals=583;Murders=584;Music=585;Mutated Creatures=586;Mutations=587;" +
        "Mute Character=588;Mysterious Family Background=589;Mysterious Illness=590;Mysterious Past=591;" +
        "Mystery Solving=592;Mythical Beasts=593;Mythology=594;Naive Protagonist=595;Narcissistic Protagonist=596;" +
        "Nationalism=597;Near-Death Experience=598;Necromancer=599;Neet=600;Netorare=601;Netorase=602;Netori=603;" +
        "Nightmares=604;Ninjas=605;Nobles=606;Non-human Protagonist=1428;Non-humanoid Protagonist=607;" +
        "Non-linear Storytelling=608;Nudity=609;Nurses=610;Obsessive Love=611;Office Romance=612;" +
        "Older Love Interests=613;Omegaverse=614;Oneshot=615;Online Romance=616;Onmyouji=617;Orcs=618;" +
        "Organized Crime=619;Orphans=621;Otaku=622;Otome Game=623;Outcasts=624;Outdoor Intercourse=625;" +
        "Outer Space=626;Overpowered Protagonist=627;Overprotective Siblings=628;Pacifist Protagonist=629;" +
        "Paizuri=630;Pansexual Protagonist=1037;Parallel Worlds=631;Parasites=632;Parent Complex=633;Parody=634;" +
        "Part-Time Job=635;Past Plays a Big Role=636;Past Trauma=637;Persistent Love Interests=638;" +
        "Personality Changes=639;Perverted Protagonist=640;Pets=641;Pharmacist=642;Philosophical=643;Phobias=644;" +
        "Phoenixes=645;Photography=646;Pill Based Cultivation=647;Pill Concocting=648;Pilots=649;Pirates=650;" +
        "Playboys=651;Playful Protagonist=652;Poetry=653;Poisons=654;Police=655;Polite Protagonist=656;" +
        "Politics=657;Polyandry=658;Polygamy=659;Poor Protagonist=660;Poor to Rich=661;Popular Love Interests=662;" +
        "Possession=663;Possessive Characters=664;Post-apocalyptic=665;Power Couple=666;Power Struggle=667;" +
        "Pragmatic Protagonist=668;Precognition=669;Pregnancy=670;Pretend Lovers=671;Previous Life Talent=672;" +
        "Priestesses=673;Priests=674;Prison=675;Proactive Protagonist=676;Programmer=677;Prophecies=678;" +
        "Prostitutes=679;Protagonist Falls in Love First=680;Protagonist Loyal to Love Interest=681;" +
        "Protagonist Strong from the Start=682;Protagonist with Multiple Bodies=683;Psychic Powers=684;" +
        "Psychopaths=685;Puppeteers=686;Quiet Characters=687;Quirky Characters=688;R-15=689;R-18=690;" +
        "Race Change=691;Racism=692;Rape=693;Rebellion=695;Reincarnated as a Monster=696;" +
        "Reincarnated as an Object=697;Reincarnated into a Game World=698;Reincarnated into Another World=699;" +
        "Reincarnation=700;Religions=701;Reluctant Protagonist=702;Reporters=703;Restaurant=704;Resurrection=705;" +
        "Returning from Another World=706;Revenge=707;Reverse Harem=708;Reverse Rape=709;Rich to Poor=710;" +
        "Righteous Protagonist=711;Rivalry=712;Romantic Subplot=713;Roommates=714;Royalty=715;RPG=1089;" +
        "Ruthless Protagonist=716;Sadistic Characters=717;Saints=718;Salaryman=719;Samurai=720;Satire=1976;" +
        "Saving the World=721;Scheming=722;Schizophrenia=723;Scientists=724;Sculptors=725;Sealed Power=726;" +
        "Second Chance=727;Secret Crush=728;Secret Identity=729;Secret Organizations=730;Secret Relationship=731;" +
        "Secretive Protagonist=732;Secrets=733;Sect Development=734;Seduction=735;" +
        "Seeing Things Other Humans Can't=736;Selfish Protagonist=737;Selfless Protagonist=738;" +
        "Seme Protagonist=739;Senpai-Kouhai Relationship=740;Sentient Objects=741;Sentimental Protagonist=742;" +
        "Serial Killers=743;Servants=744;Seven Deadly Sins=745;Seven Virtues=746;Sex Friends=747;Sexual Abuse=749;" +
        "Sexual Cultivation Technique=750;Shameless Protagonist=751;Shapeshifters=752;Sharing A Body=753;" +
        "Sharp-tongued Characters=754;Shield User=755;Shikigami=756;Short Story=757;Shota=758;Showbiz=761;" +
        "Shy Characters=762;Sibling Rivalry=763;Siblings=765;Siblings Care=764;Siblings Not Related by Blood=766;" +
        "Sickly Characters=767;Sign Language=768;Singers=769;Single Parent=770;Sister Complex=771;" +
        "Skill Assimilation=772;Skill Books=773;Skill Creation=774;Slave Harem=775;Slave Protagonist=776;" +
        "Slaves=777;Sleeping=778;Slow Growth at Start=779;Slow Romance=780;Smart Couple=781;Social Outcasts=782;" +
        "Soldiers=783;Soul Power=784;Souls=785;Spatial Manipulation=786;Spear Wielder=787;Special Abilities=788;" +
        "Special Forces=497;Spies=789;Spirit Advisor=790;Spirit Users=791;Spirits=792;Stalkers=793;" +
        "Stockholm Syndrome=794;Stoic Characters=795;Store Owner=796;Straight Seme=797;Straight Uke=798;" +
        "Strategic Battles=799;Strategist=800;Strength-based Social Hierarchy=801;Strong Love Interests=802;" +
        "Strong to Stronger=803;Stubborn Protagonist=804;Student Council=805;Student-Teacher Relationship=806;" +
        "Subtle Romance=807;Succubus=808;Sudden Strength Gain=809;Sudden Wealth=810;Suicides=811;" +
        "Summoned Hero=812;Summoning Magic=813;Superheroes=44746;Survival=814;Survival Game=815;" +
        "Sword And Magic=816;Sword Wielder=817;System Administrator=818;Teachers=819;Teamwork=820;" +
        "Technological Gap=821;Tentacles=822;Terminal Illness=823;Terrorists=824;Thieves=825;Threesome=826;" +
        "Thriller=827;Time Loop=828;Time Manipulation=829;Time Paradox=830;Time Skip=831;Time Travel=832;" +
        "Timid Protagonist=833;Tomboyish Female Lead=834;Torture=835;Toys=836;Tragic Past=837;" +
        "Transformation Ability=838;Transgender=1088;Transmigration=839;Transplanted Memories=840;" +
        "Transported into a Game World=841;Transported into Another World=842;Transported Modern Structure=843;" +
        "Trap=844;Tribal Society=845;Trickster=846;Trolls=1071;Tsundere=847;Twins=848;Twisted Personality=849;" +
        "Ugly Protagonist=850;Ugly to Beautiful=851;Unconditional Love=852;Underestimated Protagonist=853;" +
        "Unique Cultivation Technique=854;Unique Weapon User=855;Unique Weapons=856;Unlucky Protagonist=857;" +
        "Unreliable Narrator=858;Unrequited Love=859;Valkyries=860;Vampires=861;Villainess Noble Girls=862;" +
        "Virtual Reality=863;Vocaloid=864;Voice Actors=865;Voyeurism=866;Waiters=867;War Records=868;Wars=869;" +
        "Weak Protagonist=870;Weak to Strong=871;Wealthy Characters=872;Werebeasts=873;Wishes=874;Witches=875;" +
        "Wizards=876;World Hopping=877;World Invasion=1036;World Travel=878;World Tree=879;Writers=880;Wuxia=1143;" +
        "Xianxia=1142;Xuanhuan=1141;Yandere=881;Youkai=882;Younger Brothers=883;Younger Love Interests=884;" +
        "Younger Sisters=885;Zombies=886"

    const val ROYAL_ROAD: String =
        "Action=action;Adventure=adventure;AI-Assisted=ai_assisted;AI-Generated Content=ai_generated;" +
        "AI-Translated=ai_translated;Anti-Hero Lead=anti-hero_lead;Anti-Villain Lead=antivillain_lead;" +
        "Apocalypse=apocalypse;Artificial Intelligence=artificial_intelligence;Attractive Lead=attractive_lead;" +
        "Chivalry=chivalry;Comedy=comedy;Competing Love Interest=competing_love;Contemporary=contemporary;" +
        "Cozy=cozy;Crafting=crafting;Cultivation=cultivation;Cyberpunk=cyberpunk;Deck Building=deck_building;" +
        "Drama=drama;Dungeon Core=dungeon_core;Dungeon Crawler=dungeon_crawler;Dystopia=dystopia;Fantasy=fantasy;" +
        "Female Lead=female_lead;First Contact=first_contact;GameLit=gamelit;Male Gay Romance=gay_romance;" +
        "Gender Bender=gender_bender;Genetically Engineered=genetically_engineered;" +
        "Graphic Violence=graphic_violence;Grimdark=grimdark;Hard Sci-fi=hard_sci-fi;Multiple Lovers=harem;" +
        "High Fantasy=high_fantasy;Historical=historical;Horror=horror;Kingdom Building=kingdom_building;" +
        "Lesbian Romance=lesbian_romance;LitRPG=litrpg;Local Protagonist=local_protagonist;Time Loop=loop;" +
        "Low Fantasy=low_fantasy;Magic=magic;Magical Girl=magical_girl;Magitech=magitech;Male Lead=male_lead;" +
        "Martial Arts=martial_arts;Mecha=mecha;Modern Knowledge=modern_knowledge;" +
        "Monster Evolution=monster_evolution;Multiple Lead Characters=multiple_lead;Mystery=mystery;Mythos=mythos;" +
        "Non-Human Lead=non-human_lead;Non-Humanoid Lead=nonhumanoid_lead;Short Story=one_shot;Otome=otome;" +
        "Post Apocalyptic=post_apocalyptic;Profanity=profanity;Progression=progression;" +
        "Psychological=psychological;Reader Interactive=reader_interactive;Reincarnation=reincarnation;" +
        "Romance Subplot=romance;Romance=romance_main;Ruling Class=ruling_class;Satire=satire;" +
        "School Life=school_life;Sci-fi=sci_fi;Secret Identity=secret_identity;Sensitive Content=sensitive;" +
        "Sexual Content=sexuality;Slice of Life=slice_of_life;Soft Sci-fi=soft_sci-fi;Space Opera=space_opera;" +
        "Sports=sports;Steampunk=steampunk;Strategy=strategy;Strong Lead=strong_lead;" +
        "Portal Fantasy / Isekai=summoned_hero;Super Heroes=super_heroes;Supernatural=supernatural;" +
        "Survival=survival;System Invasion=system_invasion;Technologically Engineered=technologically_engineered;" +
        "Thriller=thriller;Time Travel=time_travel;Tower=tower;Tragedy=tragedy;Urban Fantasy=urban_fantasy;" +
        "Villainous Lead=villainous_lead;Virtual Reality=virtual_reality;War and Military=war_and_military;" +
        "Wuxia=wuxia"
}
