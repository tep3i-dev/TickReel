TickReel の同梱フォント

設定画面の文字は PixelMplus 10 で描きます（再生バー・出来事のログ・世界の上の表示は Minecraft 標準のままです）。

- PixelMplus 10 ... M+ FONTS PROJECT の PixelMplus（2013-06-02 版、TrueType）を、10px ちょうどに
  アンチエイリアスなしでラスタライズして変換したもの（assets/tickreel/textures/font/pmplus10_*.png）。
  M+ FONT LICENSE（自由に使える・無保証）。license_pixelmplus_j.txt / license_pixelmplus_e.txt
  出典: http://itouhiro.hatenablog.com/entry/20130602/font

英数字は Minecraft 標準のドット文字のままです（日本語だけを差し替えています）。
フォント定義（pmplus10.json）は、先に Minecraft 標準（minecraft:include/default）を参照し、次にこのフォントのかな・漢字・記号、
最後に minecraft:include/unifont の順です。どちらにも無い文字は標準の unifont で出ます。

生成物は、同じ作者の Tidbit HUD（https://github.com/tep3i-dev/Tidbit-HUD）の tools/font/bdf_to_bitmap_font.py で作ったものと同じです。
