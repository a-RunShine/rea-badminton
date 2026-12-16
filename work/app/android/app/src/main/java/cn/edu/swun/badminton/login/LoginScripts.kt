package cn.edu.swun.badminton.login

/** 注入学校页面的几段脚本；只读页面状态和填表，不改学校的请求参数。 */
object LoginScripts {

    /**
     * 返回一个对象而不是 JSON 字符串，evaluateJavascript 会直接把它序列化成
     * `{"t":"...","o":"...","r":"...","body":"..."}`，给 LoginTokenParser 读。
     */
    const val READ_STATE: String = """
        (function () {
          try {
            var body = document.body
              ? (document.body.innerText || document.body.textContent || '')
              : '';
            return {
              t: (localStorage.getItem('accessToken') || ''),
              o: (localStorage.getItem('openId') || ''),
              r: (localStorage.getItem('refreshToken') || ''),
              body: body.slice(0, 6000)
            };
          } catch (e) {
            return { t: '', o: '', r: '', body: '' };
          }
        })()
    """

    /**
     * CAS 表单是否已经出现。真实页面是英文界面（WebView 默认 en-US），
     * 所以只认稳定属性：学号 `input[name="username"]`，可见密码
     * `input#password[name="passwordText"]`（旧版是 `input[name="userPassword"]`）。
     * 不用中文文案，也不依赖布局尺寸——隐藏 WebView 里 offsetWidth 是 0。
     */
    const val FORM_READY: String = """
        (function () {
          if (document.readyState === 'loading') return false;
          if (!document.querySelector('input[name="username"]')) return false;
          var named = document.querySelector('input#password[name="passwordText"]') ||
            document.querySelector('input[name="passwordText"]');
          if (named && named.type !== 'hidden' && !named.disabled) return true;
          var candidates = document.querySelectorAll('input[type="password"]');
          for (var i = 0; i < candidates.length; i++) {
            var c = candidates[i];
            if (c.type === 'hidden') continue;
            if (c.name === 'saltPassword') continue;
            if (c.disabled) continue;
            return true;
          }
          return false;
        })()
    """

    /** 点击登录选择页上的「校内登录」。找不到返回 false，由调用方退回 docking 地址。 */
    const val CLICK_SCHOOL_LOGIN: String = """
        (function () {
          var nodes = document.querySelectorAll('button, v-uni-button, .login-type-btn');
          for (var i = 0; i < nodes.length; i++) {
            var text = (nodes[i].innerText || nodes[i].textContent || '').trim();
            if (text.indexOf('校内登录') >= 0) {
              nodes[i].click();
              return true;
            }
          }
          return false;
        })()
    """

    /**
     * 填 CAS 的学号/密码并提交。验证码可见且为空时不提交，交给用户手动完成。
     * 密码经 JsStrings.quote 注入，不拼字符串。
     *
     * 定位按 #8 实测的真实结构：
     * - 学号 `input[name="username"]`
     * - 可见密码 `input#password[name="passwordText"][type="password"]`
     * - 隐藏的 `input#saltPassword[name="saltPassword"]` 由页面自己的提交逻辑加密后写入，
     *   这里不能碰。
     * 旧版 PC 页面的 `userPassword` 通过「第一个可见密码框」兜底；全程不看中文文案。
     */
    fun fillCas(username: String, password: String): String = """
        (function () {
          function fire(el, type) {
            var ev;
            try {
              ev = new Event(type, { bubbles: true });
            } catch (e) {
              try {
                ev = document.createEvent('Event');
                ev.initEvent(type, true, false);
              } catch (e2) {
                return;
              }
            }
            try { el.dispatchEvent(ev); } catch (e3) {}
          }
          function fill(el, value) {
            try { if (el.focus) el.focus(); } catch (e) {}
            el.value = value;
            fire(el, 'input');
            fire(el, 'change');
            fire(el, 'keyup');
            fire(el, 'blur');
          }
          function isShown(el) {
            // 逐级看祖先：学校的验证码容器是用父级 class（display:none）藏起来的，
            // 只看元素自身的 computed style 会把藏起来的验证码当成可见，导致不提交。
            var node = el;
            while (node && node.nodeType === 1) {
              try {
                var s = window.getComputedStyle(node);
                if (s && (s.display === 'none' || s.visibility === 'hidden')) return false;
              } catch (e) {}
              try { if (node.hidden) return false; } catch (e2) {}
              node = node.parentElement;
            }
            return true;
          }
          function visiblePassword() {
            var named = document.querySelector('input#password[name="passwordText"]') ||
              document.querySelector('input[name="passwordText"]');
            if (named && named.type !== 'hidden' && !named.disabled) return named;
            var candidates = document.querySelectorAll('input[type="password"]');
            for (var i = 0; i < candidates.length; i++) {
              var c = candidates[i];
              if (c.type === 'hidden') continue;
              if (c.name === 'saltPassword') continue;
              if (c.disabled) continue;
              return c;
            }
            return null;
          }

          var p = visiblePassword();
          if (!p) return 'form-missing';
          var form = p.form || (p.closest ? p.closest('form') : null);
          if (!form) return 'form-missing';
          // Two name="username" inputs may exist (phone login and student login);
          // take the one in the same form as the password field.
          var u = form.querySelector('input[name="username"]') ||
            document.querySelector('input[name="username"]');
          if (!u) return 'form-missing';

          fill(u, ${JsStrings.quote(username)});
          fill(p, ${JsStrings.quote(password)});

          var cap = form.querySelector('#captcha') ||
            form.querySelector('input[name="captcha"]') ||
            form.querySelector('input[name="captchaCode"]');
          if (cap && cap.type !== 'hidden' && !cap.disabled && !cap.value && isShown(cap)) {
            return 'captcha-required';
          }

          var submit = form.querySelector('#login_submit') ||
            document.querySelector('#login_submit') ||
            form.querySelector('.btn_login, button[type="submit"], input[type="submit"]') ||
            document.querySelector('.btn_login, button[type="submit"], input[type="submit"]');
          if (submit) { submit.click(); return 'submitted'; }
          return 'submit-missing';
        })()
    """
}
