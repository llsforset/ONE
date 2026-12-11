rootProject.name = "ONE"

include(":composeApp")

pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        // 阿里云 EMAS 移动推送的 SDK（安卓，见 composeApp 的 EmasPush）只在阿里云自己的仓库里。
        // 只去这里找 com.aliyun 开头的，别的依赖照旧走上面两个
        maven {
            url = uri("https://maven.aliyun.com/nexus/content/repositories/releases/")
            content { includeGroupByRegex("com\\.aliyun\\..*") }
        }
        // 阿里云推送的厂商通道里，华为、荣耀自己的推送 SDK 只在它们各自的仓库里（小米、OPPO、vivo 的在阿里云那个仓库里）。
        // 各自只去找自己家的
        maven {
            url = uri("https://developer.huawei.com/repo/")
            content { includeGroupByRegex("com\\.huawei.*") }
        }
        maven {
            url = uri("https://developer.hihonor.com/repo")
            content { includeGroupByRegex("com\\.hihonor.*") }
        }
    }
}
