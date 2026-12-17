<template>
  <div class="login-view">
    <section class="login-panel">
      <HubIcon name="logo" :size="44" />
      <h1>登录任务舱</h1>
      <el-form ref="formRef" class="login-form" :model="form" :rules="rules" @submit.prevent="handleLogin">
        <el-form-item prop="phone">
          <label for="phone" class="form-label">手机号</label>
          <el-input
            id="phone"
            v-model="form.phone"
            placeholder="请输入手机号"
            autocomplete="username"
            inputmode="tel"
          />
        </el-form-item>

        <el-form-item prop="password">
          <label for="password" class="form-label">登录密码</label>
          <el-input
            id="password"
            v-model="form.password"
            type="password"
            placeholder="请输入密码"
            autocomplete="current-password"
          />
        </el-form-item>

        <el-button native-type="submit" type="primary" class="btn btn-primary login-btn" :loading="loading">
          {{ loading ? '正在验证身份...' : '立即登录' }}
        </el-button>
      </el-form>

      <div class="login-actions">
        <span>还没有账号？</span>
        <el-button class="btn btn-ghost register-link" @click="showRegister = true">
          立即注册
        </el-button>
      </div>
    </section>

    <el-dialog
      v-model="showRegister"
      :close-on-click-modal="false"
      :show-close="!registering"
      :close-on-press-escape="!registering"
      title="创建新账号"
      width="400px"
      destroy-on-close
      @opened="dialogFocus?.focus()"
    >
      <el-form ref="registerFormRef" :model="registerForm" :rules="registerRules" label-position="top" @submit.prevent="handleRegister">
        <el-form-item label="手机号" prop="phone">
          <el-input ref="dialogFocus" v-model="registerForm.phone" placeholder="11 位手机号" />
        </el-form-item>
        <el-form-item label="昵称" prop="nickname">
          <el-input v-model="registerForm.nickname" placeholder="如何称呼您？" />
        </el-form-item>
        <el-form-item label="设置密码" prop="password">
          <el-input v-model="registerForm.password" type="password" placeholder="至少 6 位字符" show-password />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button class="btn btn-ghost" :disabled="registering" @click="showRegister = false">
          取消
        </el-button>
        <el-button class="btn btn-primary" :disabled="registering" @click="handleRegister" type="primary">
          确认注册
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import client from '@/api/client'

const router = useRouter()
const authStore = useAuthStore()
const formRef = ref()
const registerFormRef = ref()
const dialogFocus = ref()
const loading = ref(false)
const registering = ref(false)
const showRegister = ref(false)

const form = reactive({ phone: '', password: '' })
const registerForm = reactive({ phone: '', nickname: '', password: '' })

const rules = {
  phone: [{ required: true, message: '请输入手机号', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }],
}

const registerRules = {
  phone: [{ required: true, message: '请输入手机号', trigger: 'blur' }],
  nickname: [{ required: true, message: '请输入昵称', trigger: 'blur' }],
  password: [
    { required: true, message: '请输入密码', trigger: 'blur' },
    { min: 6, message: '密码至少6位', trigger: 'blur' },
  ],
}

async function handleLogin() {
  if (loading.value) return
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid || loading.value) return

  loading.value = true
  try {
    const res: any = await client.post('/auth/login', form)
    if (res.code === 0) {
      authStore.setUser(res.data)
      ElMessage.success('欢迎回来')
      await router.replace('/gantt')
    } else {
      ElMessage.error(res.message || '登录失败')
    }
  } catch (err: any) {
    ElMessage.error('服务连接异常')
  } finally {
    loading.value = false
  }
}

async function handleRegister() {
  const valid = await registerFormRef.value?.validate().catch(() => false)
  if (!valid) return

  registering.value = true
  try {
    const res: any = await client.post('/auth/register', registerForm)
    if (res.code === 0) {
      authStore.setUser(res.data)
      ElMessage.success('注册成功')
      showRegister.value = false
      await router.replace('/gantt')
    } else {
      ElMessage.error(res.message || '注册失败')
    }
  } catch (err: any) {
    ElMessage.error('注册异常')
  } finally {
    registering.value = false
  }
}
</script>
