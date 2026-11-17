<template>
  <footer class="app-footer">
    <div class="page-content app-footer__inner">
      <p class="app-footer__line">
        MySpringTV · 仿哔哩哔哩网页版的学习项目，与哔哩哔哩无隶属关系
      </p>
    </div>
  </footer>
</template>

<style scoped>
.app-footer {
  margin-top: 48px;
  padding: 24px 0 32px;
  border-top: 1px solid var(--line-2);
  background: var(--bg-0);
}

.app-footer__inner {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.app-footer__line {
  font-size: 12px;
  line-height: 18px;
  color: var(--text-2);
}
</style>
