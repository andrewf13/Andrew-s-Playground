const ICON={
light:'....y..../....y..../.y..y..y./..y...y../....w..../yy.www.yy/....w..../..y...y../.y.....y.',
probe:'....r..../....w..../...www.../..wbbbw../..wbbbw../..wbbbw../...www.../..w...w../.w.....w.',
cam:'........./..www..../wwwwwwww./wggggggw./wgbbbggww/wgbbbggww/wggggggw./wwwwwwww./.........',
rewind:'........./...c...c./..cc..cc./.ccc.ccc./cccccccc./.ccc.ccc./..cc..cc./...c...c./.........',
menu:'........./wwwwwwwww/........./........./wwwwwwwww/........./........./wwwwwwwww/.........',
go:'....c..../...ccc.../..ccccc../.ccccccc./ccccccccc/...ccc.../...ccc.../...ccc.../.........',
back:'...o...../...ooo.../...ooo.../...ooo.../ooooooooo/.ooooooo./..ooooo../...ooo.../....o....',
bed:'........./w......../w......../wwwrrrrrr/wwwrrrrrr/sssssssss/s.......s/s.......s/.........',
star:'....y..../....y..../...yyy.../yyyyyyyyy/.yyyyyyy./..yyyyy../..yy.yy../.yy...yy./.........',
lock:'...www.../..w...w../..w...w../.yyyyyyy./.yyyoyyy./.yyyoyyy./.yyyyyyy./........./.........',
block:'ggggggggg/ggggggggg/gsgsgsgsg/sssssssss/ssSsssSss/sssssssss/sSsssssSs/ssssSssss/sssssssss',
hole:'..ooooo../.o.....o./o..kkk..o/o.kkkkk.o/yykkkkkyy/o.kkkkk.o/o..kkk..o/.o.....o./..ooooo..'};
const ICOL={y:'#ffd84d',w:'#f6eedd',r:'#ff6b6b',b:'#6ee7e4',g:'#8fd06a',G:'#ff6b6b',c:'#6ee7e4',o:'#ffa04d',s:'#a9713f',S:'#7d4f29',k:'#07060f'};
const icon=n=>'<svg class="ic" viewBox="0 0 9 9" aria-hidden="true">'+ICON[n].split('/').map((row,y)=>[...row].map((c,x)=>c==='.'?'':`<rect x="${x}" y="${y}" width="1.02" height="1.02" fill="${ICOL[c]}"/>`).join('')).join('')+'</svg>';
