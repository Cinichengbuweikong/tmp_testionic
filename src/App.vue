<script>
import HelloWorld from './components/HelloWorld.vue';

export default {
  components: {
    HelloWorld,
  },
  computed: {
    // 体验页（Python / 终端 / xterm）要全屏，不显示这个演示用的头部
    fullscreenPage() {
      return (
        this.$route.name === 'python-playground' ||
        this.$route.name === 'terminal-playground' ||
        this.$route.name === 'xterm-playground' ||
        this.$route.name === 'automation-playground' ||
        this.$route.name === 'local-server-playground'
      );
    },
  },
  watch: {
    fullscreenPage: {
      immediate: true,
      handler(v) {
        // 演示壳的 body 是 flex 居中 + #app 有 grid/padding，体验页需要解除
        document.body.classList.toggle('app-playground', !!v);
      },
    },
  },
  beforeDestroy() {
    document.body.classList.remove('app-playground');
  },
};
</script>

<template>
  <div id="app" :class="{ 'app-fullscreen': fullscreenPage }">
    <header v-if="!fullscreenPage">
      <img alt="Vue logo" class="logo" src="@/assets/logo.svg" width="125" height="125" />

      <div class="wrapper">
        <HelloWorld msg="You did it!" />

        <nav>
          <router-link to="/">Home</router-link>
          <router-link to="/python">Python</router-link>
          <router-link to="/terminal">Terminal</router-link>
          <router-link to="/xterm">Xterm</router-link>
          <router-link to="/automation">Automation</router-link>
          <router-link to="/local-server">Local Server</router-link>
          <router-link to="/plugin-test">Plugin Test</router-link>
          <router-link to="/about">About</router-link>
        </nav>
      </div>
    </header>

    <router-view />
  </div>
</template>

<style scoped>
header {
  line-height: 1.5;
  max-height: 100vh;
}

.logo {
  display: block;
  margin: 0 auto 2rem;
}

nav {
  width: 100%;
  font-size: 12px;
  text-align: center;
  margin-top: 2rem;
}

nav a.router-link-exact-active {
  color: var(--color-text);
}

nav a.router-link-exact-active:hover {
  background-color: transparent;
}

nav a {
  display: inline-block;
  padding: 0 1rem;
  border-left: 1px solid var(--color-border);
}

nav a:first-of-type {
  border: 0;
}

@media (min-width: 1024px) {
  header {
    display: flex;
    place-items: center;
    padding-right: calc(var(--section-gap) / 2);
  }

  .logo {
    margin: 0 2rem 0 0;
  }

  header .wrapper {
    display: flex;
    place-items: flex-start;
    flex-wrap: wrap;
  }

  nav {
    text-align: left;
    margin-left: -1rem;
    font-size: 1rem;

    padding: 1rem 0;
    margin-top: 1rem;
  }
}
</style>

<style>
/* Python / 终端体验页：解除演示壳的居中布局与宽度限制，让页面占满整屏 */
body.app-playground {
  display: block;
  place-items: initial;
  margin: 0;
  overflow: hidden;
}
#app.app-fullscreen {
  max-width: none;
  width: 100%;
  height: 100vh;
  margin: 0;
  padding: 0;
  display: block;
}
</style>
