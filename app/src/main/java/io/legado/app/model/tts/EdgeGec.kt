package io.legado.app.model.tts

// Edge TTS Sec-MS-GEC v2 令牌生成（定制 SHA-256 + CS-64，移植自 edge-tts 7.x drm.py）
// 已经过 Java 镜像逐字节对拍验证
object EdgeGec {
  const val MASK = 0xFFFFFFFFL
  const val WIN_EPOCH = 11644473600.0
  const val S_TO_NS = 1000000000.0
  const val TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4"

val SHA_INIT = longArrayOf(
  0x6a09e667,0xbb67ae85,0x3c6ef372,0xa54ff53a,0x510e527f,0x9b05688c,0x1f83d9ab,0x5be0cd19
);
val SHA_STATE = longArrayOf(
  0xfd9fbea2,0x91243ce7,0xbe499094,0xcd2e1e0a,0x6c006f49,0x4bd35ab,0xfeb0a7e4,0x3effbd2
);
val SHA_SCHEDULE = longArrayOf(
  0xeb24bf9e,0x1558691f,0xa0c09ee2,0xcfa32ba,0xa622ee8c,0xd1dd9491,0xc0dd25a0,0xf9e70ab6,0xf0c31573,0x7058ce4e,0x7188e606,0xe5ab33,
  0xd258b060,0x72766564
);
val SHA_ROUND = longArrayOf(
  0x428a2f98,0x71374491,0xb5c0fbcf,0xe9b5dba5,0x3956c25b,0x59f111f1,0x923f82a4,0xab1c5ed5,0xd807aa98,0x12835b01,0x243185be,0x550c7dc3,
  0x72be5d74,0x80deb1fe,0x9bdc06a7,0xc19bf174,0xe49b69c1,0xefbe4786,0xfc19dc6,0x240ca1cc,0x2de92c6f,0x4a7484aa,0x5cb0a9dc,0x76f988da,
  0x983e5152,0xa831c66d,0xb00327c8,0xbf597fc7,0xc6e00bf3,0xd5a79147,0x6ca6351,0x14292967,0x27b70a85,0x2e1b2138,0x4d2c6dfc,0x53380d13,
  0x650a7354,0x766a0abb,0x81c2c92e,0x92722c85,0xa2bfe8a1,0xa81a664b,0xc24b8b70,0xc76c51a3,0xd192e819,0xd6990624,0xf40e3585,0x106aa070,
  0x19a4c116,0x1e376c08,0x2748774c,0x34b0bcb5,0x391c0cb3,0x4ed8aa4a,0x5b9cca4f,0x682e6ff3,0x748f82ee,0x78a5636f,0x84c87814,0x8cc70208,
  0x90befffa,0xa4506ceb,0xbef9a3f7,0xc67178f2
);
val SHA_BLOCK = longArrayOf(
  0x428a2f98,0x71374491,0xb5c0fbcf,0xe9b5dba5,0x3956c25b,0x59f111f1,0x923f82a4,0xab1c5ed5,0xd807aa98,0x12835b01,0x243185be,0x550c7dc3,
  0x72be5d74,0x80deb1fe,0xc9dc06a7,0xc19bf174,0xe49b69c1,0xefbe4786,0xfc19dc6,0x240ca1cc,0x2de92c6f,0x4a7484aa,0x5cb0a9dc,0x76f988da,
  0x983e5152,0xa831c66d,0xb00327c8,0xbf597fc7,0xc6e00bf3,0xd5a79147,0x6ca6351,0x14292967,0x27b70a85,0x2e1b2138,0x4d2c6dfc,0x53380d13,
  0x650a7354,0x766a0abb,0x81c2c92e,0x92722c85,0xa2bfe8a1,0xa81a664b,0xc24b8b70,0xc76c51a3,0xd192e819,0xd6990624,0xf40e3585,0x106aa070,
  0x19a4c116,0x1e376c08,0x2748774c,0x34b0bcb5,0x391c0cb3,0x4ed8aa4a,0x5b9cca4f,0x682e6ff3,0x748f82ee,0x78a5636f,0x84c87814,0x8cc70208,
  0x90befffa,0xa4506ceb,0xbef9a3f7,0xc67178f2
);
  val SHA_ADJ = 0xC9DC06A7L;
  val SIG0_ADJ = 0x59C0B80L;
  val SIG1_ADJ = 0xB92C0L;
  val CS_FACTOR = 0x82893933L;
  val CS_ADJ0 = 0xF2F90B1AL;
  val CS_ADJ1 = 0xB1A0000L;
  val CS_COEF_A = longArrayOf( 0xe82e91b1,0x44de24c6,0x3beb65bc,0xc89c5933,0x8d1ec211,0x314ef5d5,0xe92491b1,0xf0a5b9d5,0x6064cf3,0xda79fa60,0xbed20560,0x89f9c9f8,0x35fa38c6,0xcb49e3c6 );
  val CS_COEF_B = longArrayOf( 0xb32700d0,0x88dff51d,0x29514038,0xb328cbdf,0xd405b4d5,0x26e55f3c,0x607801c6,0x82b2c1fb,0xfa51a3da,0x207cc464,0x3c3c74f3,0xd2d14b61,0xbb04a2c1,0xc5626167 );

  fun rol16(v: Long): Long { val x = v and MASK; return ((x shl 16) or (x ushr 16)) and MASK }
  fun sigma0(v: Long): Long = ((v ushr 7) xor (v shl 25) xor (v ushr 18) xor (v shl 14) xor (v ushr 3)) and MASK
  fun sigma1(v: Long): Long = ((v ushr 17) xor (v shl 15) xor (v ushr 19) xor (v shl 13) xor (v ushr 10)) and MASK
  fun rotr(v: Long, n: Int): Long { val x = v and MASK; return ((x ushr n) or (x shl (32 - n))) and MASK }

  fun shaRounds(st: LongArray, words: LongArray, firstRound: Int) {
    var a=st[0]; var b=st[1]; var c=st[2]; var d=st[3]
    var e=st[4]; var f=st[5]; var g=st[6]; var h=st[7]
    val Ks = if (firstRound==14) SHA_BLOCK else SHA_ROUND
    for (i in firstRound until 64) {
      val sig1 = rotr(e,6) xor rotr(e,11) xor rotr(e,25)
      val ch   = g xor (e and (f xor g))
      val sig0 = rotr(a,2) xor rotr(a,13) xor rotr(a,22)
      val maj  = (a and b) or (c and (a or b))
      val t1 = h + sig1 + ch + Ks[i] + words[i]
      val t2 = sig0 + maj
      val na=(t1+t2) and MASK; val ne=(d+t1) and MASK
      h=g; g=f; f=e; e=ne; d=c; c=b; b=a; a=na
    }
    st[0]=a and MASK; st[1]=b and MASK; st[2]=c and MASK; st[3]=d and MASK
    st[4]=e and MASK; st[5]=f and MASK; st[6]=g and MASK; st[7]=h and MASK
  }

  fun expand(words: LongArray, firstWord: Int) {
    for (i in firstWord until 64) {
      val x = words[i-2]; val y = words[i-15]
      val s1 = (x ushr 17) xor (x shl 15) xor (x ushr 19) xor (x shl 13) xor (x ushr 10)
      val s0 = (y ushr 7) xor (y shl 25) xor (y ushr 18) xor (y shl 14) xor (y ushr 3)
      words[i] = (s1 + words[i-7] + s0 + words[i-16]) and MASK
    }
  }

  fun shaInit(salt: ByteArray): LongArray {
    val w = LongArray(64)
    w[14] = (((salt[0].toInt() and 0xFF) shl 16) or ((salt[1].toInt() and 0xFF) shl 8) or (salt[2].toInt() and 0xFF)).toLong()
    w[15] = (((salt[3].toInt() and 0xFF) shl 24) or ((salt[4].toInt() and 0xFF) shl 16) or ((salt[5].toInt() and 0xFF) shl 8) or (salt[6].toInt() and 0xFF)).toLong()
    for (index in 16 until 30) {
      var value = SHA_SCHEDULE[index-16]
      if (index-2>=14) value += if (index==16) sigma1(w[index-2]) xor SIG1_ADJ else sigma1(w[index-2])
      if (index-7>=14) value += w[index-7]
      if (index-15>=14) value += if (index==29) sigma0(w[index-15]) xor SIG0_ADJ else sigma0(w[index-15])
      w[index] = value and MASK
    }
    w[30] = (sigma1(w[28]) + w[23] + sigma0(w[15]) + w[14] + SHA_ADJ - SHA_ROUND[14]) and MASK
    expand(w, 31)
    val working = SHA_STATE.copyOf()
    shaRounds(working, w, 14)
    val out = LongArray(8)
    for (i in 0 until 8) out[i] = (SHA_INIT[i] + working[i]) and MASK
    return out
  }

  fun shaDigest(data: ByteArray): ByteArray {
    if (data.size < 7) throw IllegalArgumentException("salt>=7")
    val length = 57 + data.size
    val zeros = ((55 - length) % 64 + 64) % 64
    val padded = ByteArray((data.size-7) + 1 + zeros + 8)
    System.arraycopy(data, 7, padded, 0, data.size-7)
    var p = data.size-7
    padded[p++] = 0x80.toByte()
    for (i in 0 until zeros) padded[p++] = 0
    val bitlen = length.toLong()*8
    for (i in 0 until 8) padded[p+i] = ((bitlen ushr ((7-i)*8)) and 0xFF).toByte()
    val state = shaInit(data.copyOfRange(0, 7))
    for (off in 0 until padded.size step 64) {
      val words = LongArray(64)
      for (i in 0 until 16) {
        val b = off + i*4
        words[i] = ((padded[b].toLong() and 0xFF) shl 24) or ((padded[b+1].toLong() and 0xFF) shl 16) or
                   ((padded[b+2].toLong() and 0xFF) shl 8) or (padded[b+3].toLong() and 0xFF)
      }
      expand(words, 16)
      val working = state.copyOf()
      shaRounds(working, words, 0)
      for (i in 0 until 8) state[i] = (state[i] + working[i]) and MASK
    }
    val out = ByteArray(32)
    for (i in 0 until 8) {
      out[i*4] = ((state[i] ushr 24) and 0xFF).toByte()
      out[i*4+1] = ((state[i] ushr 16) and 0xFF).toByte()
      out[i*4+2] = ((state[i] ushr 8) and 0xFF).toByte()
      out[i*4+3] = (state[i] and 0xFF).toByte()
    }
    return out
  }

  fun wordsLe4Even(data: ByteArray): LongArray {
    val cnt = data.size/4 + if (data.size%4==0) 0 else 1
    val words = LongArray(cnt + if (cnt%2==1) 1 else 0)
    for (i in 0 until cnt) {
      val base = i*4; var v = 0L
      if (base < data.size) v = (data[base].toLong() and 0xFF)
      if (base+1 < data.size) v = v or ((data[base+1].toLong() and 0xFF) shl 8)
      if (base+2 < data.size) v = v or ((data[base+2].toLong() and 0xFF) shl 16)
      if (base+3 < data.size) v = v or ((data[base+3].toLong() and 0xFF) shl 24)
      words[i] = v
    }
    return words
  }

  fun cs64(data: ByteArray, digest: ByteArray): LongArray {
    val keyA = ((digest[0].toLong() and 0xFF) or ((digest[1].toLong() and 0xFF) shl 8) or
               ((digest[2].toLong() and 0xFF) shl 16) or ((digest[3].toLong() and 0xFF) shl 24)) or 1
    val keyB = ((digest[4].toLong() and 0xFF) or ((digest[5].toLong() and 0xFF) shl 8) or
               ((digest[6].toLong() and 0xFF) shl 16) or ((digest[7].toLong() and 0xFF) shl 24)) or 1
    val factorA = (keyA*CS_FACTOR) and MASK; val factorB = (keyB*CS_FACTOR) and MASK
    val terms = LongArray(14); val offsets = LongArray(14)
    for (i in 0 until 14) {
      terms[i] = (CS_COEF_A[i] * if (i%2==0) factorA else factorB) and MASK
      offsets[i] = CS_COEF_B[i]
    }
    val wsrc = ByteArray(1+data.size)
    System.arraycopy(data, 0, wsrc, 1, data.size)
    val words = wordsLe4Even(wsrc)
    val t2 = LongArray(14+words.size); val o2 = LongArray(14+words.size)
    System.arraycopy(terms,0,t2,0,14); System.arraycopy(offsets,0,o2,0,14)
    for (i in words.indices) {
      val word = words[i]
      var term = word * if (i%2==0) keyA else keyB
      var offset = rol16(word) * if (i%2==0) 0xEF0569FB else 0xC31713DB
      if (i==0) { term += CS_ADJ0*factorA; offset += CS_ADJ1 }
      t2[14+i] = term and MASK; o2[14+i] = offset and MASK
    }
    var swapAcc=0L; var swapLast=0L; var state=0L; var acc=0L
    val n = t2.size
    var idx = 0
    while (idx < n) {
      val x = t2[idx]; val y = t2[idx+1]
      var t = rol16((o2[idx]+x) and MASK)
      var q = (t*0x76F50F34L) and MASK
      swapAcc += ((rol16(q)*0xC3EFEA97L + q) and MASK)
      t = rol16((o2[idx+1]+y) and MASK)
      q = (t*0x1881CE3CL) and MASK
      swapLast = ((rol16(q)*0x35BD1EC9L + q) and MASK)
      swapAcc = (swapAcc+swapLast) and MASK
      state = (state*keyA+x) and MASK
      state = (rol16(state)*0xCF98B111L) and MASK
      state = (rol16(state)*0x87085B9FL) and MASK
      state = (rol16(state)*0x12CEB96DL) and MASK
      state = (rol16(state)*0x257E1D83L) and MASK
      acc = (acc+state) and MASK
      var tt = (state*keyB+y) and MASK
      tt = (rol16(tt)*0xA27416F5L) and MASK
      tt = (rol16(tt)*0xD38396FFL) and MASK
      state = (rol16((rol16(tt)*0x7C932B89L) and MASK)*0xBFA49F69L) and MASK
      acc = (acc+state) and MASK
      idx += 2
    }
    return longArrayOf(swapLast xor state, swapAcc xor acc)
  }

  fun le32(v: Long): String = String.format("%02X%02X%02X%02X",
      (v and 0xFF), ((v ushr 8) and 0xFF), ((v ushr 16) and 0xFF), ((v ushr 24) and 0xFF))

  fun generateSecMsGecV2(unixTimestamp: Double): String {
    var ticks = unixTimestamp + WIN_EPOCH
    ticks -= ticks % 300
    ticks = ticks * S_TO_NS / 100
    val str = String.format("%.0f", ticks) + TOKEN
    val data = str.toByteArray()
    val digest = shaDigest(data)
    val c = cs64(data, digest)
    val sb = StringBuilder()
    for (b in digest) sb.append(String.format("%02X", b.toInt() and 0xFF))
    return le32(c[0]) + le32(c[1]) + "-" + sb
  }

  fun now(): String = generateSecMsGecV2(System.currentTimeMillis() / 1000.0)
}
