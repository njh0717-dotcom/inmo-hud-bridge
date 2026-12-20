package com.inmohud.bridge

import org.json.JSONObject

/**
 * map.html의 설정 플레이스홀더에 카카오 JavaScript 키를 주입한다.
 * JSONObject로 직렬화하므로 따옴표·`</script>` 등이 이스케이프된다. 키는 메모리 내 HTML에만 존재하며 로그하지 않는다.
 */
object MapHtmlBuilder {
    const val CONFIG_PLACEHOLDER = "/*INMO_CFG*/{}"

    /** 이 baseURL(Origin)을 카카오 개발자 콘솔 Web 플랫폼 도메인에 등록해야 카카오맵이 로드된다. */
    const val BASE_URL = "https://njh0717-dotcom.github.io/"

    fun inject(html: String, kakaoJsKey: String): String {
        val cfg = JSONObject().put("kakaoKey", kakaoJsKey.trim()).toString()
        return html.replace(CONFIG_PLACEHOLDER, cfg)
    }
}
