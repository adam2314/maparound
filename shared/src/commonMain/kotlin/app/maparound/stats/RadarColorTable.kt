package app.maparound.stats

// RainViewer's "Universal Blue" radar colours (its colour scheme 2, the one its free API serves),
// by dBZ: from https://www.rainviewer.com/files/rainviewer_api_colors_table.csv, its fourth column;
// the first block is rain, the second snow. Generated from that file; alpha left out (pixels
// fainter than [RadarColors.MIN_ALPHA] are nothing).

internal object RadarColorTable {
    /** dBZ:RRGGBB, rain. */
    const val RAIN =
            "-10:636159 -9:66635a -8:69665c -7:6c685d -6:6f6b5f -5:726e61 -4:757062 -3:787364 -2:7c7565 " +
            "-1:7f7867 0:827b69 1:857d6a 2:88806c 3:8b826d 4:8e856f 5:928871 6:9e9375 7:aa9e79 8:b6a97e " +
            "9:c2b482 10:cec087 11:d2c48b 12:d6c88f 13:dacc93 14:ded097 15:88ddee 16:6cd1eb 17:51c5e8 " +
            "18:36bae5 19:1baee2 20:00a3e0 21:009ad5 22:0091ca 23:0088bf 24:007fb4 25:0077aa 26:0070a3 " +
            "27:00699c 28:006295 29:005b8e 30:005588 31:005180 32:004e78 33:004a70 34:004768 35:ffee00 " +
            "36:ffe000 37:ffd200 38:ffc500 39:ffb700 40:ffaa00 41:ff9f00 42:ff9500 43:ff8b00 44:ff8100 " +
            "45:ff4400 46:f23600 47:e62800 48:d91b00 49:cd0d00 50:c10000 51:a80000 52:8f0000 53:760000 " +
            "54:5d0000 55:ffaaff 56:ff9fff 57:ff95ff 58:ff8bff 59:ff81ff 60:ff77ff 61:ff6cff 62:ff62ff " +
            "63:ff58ff 64:ff4eff 65:ffffff 66:ffffff 67:ffffff 68:ffffff 69:ffffff 70:ffffff 71:ffffff " +
            "72:ffffff 73:ffffff 74:ffffff 75:00ff00 76:00ff00 77:00ff00 78:00ff00 79:00ff00 80:00ff00 " +
            "81:00ff00 82:00ff00 83:00ff00 84:00ff00 85:00ff00 86:00ff00 87:00ff00 88:00ff00 89:00ff00 " +
            "90:00ff00 91:00ff00 92:00ff00 93:00ff00 94:00ff00 95:00ff00"

    /** dBZ:RRGGBB, snow. */
    const val SNOW =
            "-9:ceffff -8:cdffff -7:ccffff -6:cbffff -5:cbffff -4:caffff -3:c9ffff -2:c8ffff -1:c7ffff " +
            "0:c7ffff 1:c6ffff 2:c5ffff 3:c4ffff 4:c3ffff 5:c3ffff 6:c2ffff 7:c1ffff 8:c0ffff 9:bfffff " +
            "10:bfffff 11:b8f8ff 12:b2f2ff 13:abebff 14:a5e5ff 15:9fdfff 16:98d8ff 17:92d2ff 18:8bcbff " +
            "19:85c5ff 20:7fbfff 21:78b8ff 22:72b2ff 23:6babff 24:65a5ff 25:5f9fff 26:5b9bff 27:5898ff " +
            "28:5595ff 29:5292ff 30:4f8fff 31:4b8bff 32:4888ff 33:4585ff 34:4282ff 35:3f7fff 36:3b7bff " +
            "37:3878ff 38:3575ff 39:3272ff 40:2f6fff 41:2b6bff 42:2868ff 43:2565ff 44:2262ff 45:1f5fff " +
            "46:1b5bff 47:1858ff 48:1555ff 49:1252ff 50:0f4fff 51:0c4bff 52:0948ff 53:0645ff 54:0242ff " +
            "55:003fff 56:003bff 57:0038ff 58:0035ff 59:0032ff 60:002fff 61:002bff 62:0028ff 63:0025ff " +
            "64:0022ff 65:001fff 66:001bff 67:0018ff 68:0015ff 69:0012ff 70:000fff 71:000cff 72:0009ff " +
            "73:0006ff 74:0002ff 75:0000ff 76:0000ff 77:0000ff 78:0000ff 79:0000ff 80:0000ff 81:0000ff " +
            "82:0000ff 83:0000ff 84:0000ff 85:0000ff 86:0000ff 87:0000ff 88:0000ff 89:0000ff 90:0000ff " +
            "91:0000ff 92:0000ff 93:0000ff 94:0000ff 95:0000ff"
}
