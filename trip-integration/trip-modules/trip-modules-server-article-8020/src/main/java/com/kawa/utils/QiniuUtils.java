package com.kawa.utils;


import com.google.gson.Gson;
import com.qiniu.common.QiniuException;
import com.qiniu.common.Zone;
import com.qiniu.http.Response;
import com.qiniu.storage.BucketManager;
import com.qiniu.storage.Configuration;
import com.qiniu.storage.UploadManager;
import com.qiniu.storage.model.DefaultPutRet;
import com.qiniu.util.Auth;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.Base64Utils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 七牛云工具类
 */
@Component
public class QiniuUtils {

    @Value("${qiniu.accessKey}")
    public String accessKey;

    @Value("${qiniu.secretKey}")
    public String secretKey;

    @Value("${qiniu.bucket}")
    public String bucket;

    //外链域名
    @Value("${qiniu.domainName}")
    public String domainName;

    /**
     * 存储区域：auto（默认，自动识别）/ zone0 华东 / zone1 华北 / zone2 华南
     *
     * <p>之前这里写死了 zone0，bucket 在华南时上传会报
     * {@code incorrect region, please use up-z2.qiniup.com}，改成按配置来。
     * （qiniu-java-sdk 7.2.0 只提供 zone0/zone1/zone2/autoZone）
     */
    @Value("${qiniu.zone:auto}")
    public String zone = "auto";

    /** 没配七牛时，图片落到本地目录，由 /uploads/** 提供访问（本地演示用） */
    @Value("${qiniu.local-dir:uploads}")
    public String localDir = "uploads";

    /** 是否本地存储模式：没填 accessKey/secretKey 就是 */
    public boolean localMode() {
        return forceLocal || StringUtils.isBlank(accessKey) || StringUtils.isBlank(secretKey) || StringUtils.isBlank(bucket);
    }

    /** 强制走本地存储（演示环境用，配了七牛也不上传） */
    @Value("${qiniu.local-mode:false}")
    public boolean forceLocal = false;

    /** 七牛上传失败时是否降级存本地 */
    @Value("${qiniu.fallback-local:true}")
    public boolean fallbackLocal = true;

    private static final org.slf4j.Logger UPLOAD_LOG =
            org.slf4j.LoggerFactory.getLogger(QiniuUtils.class);

    /** 拼对外访问地址：本地模式走 /uploads，否则用七牛外链域名 */
    public String urlOf(String fileName) {
        if (localMode()) {
            String base = StringUtils.isBlank(domainName)
                    ? "http://127.0.0.1:9999/article/uploads" : domainName;
            if (base.endsWith("/")) {
                base = base.substring(0, base.length() - 1);
            }
            return base + "/" + fileName;
        }
        return domainName + fileName;
    }

    /** 本地保存并返回访问地址 */
    public String saveLocal(byte[] bytes, String fileName) {
        try {
            java.io.File dir = new java.io.File(localDir);
            if (!dir.exists() && !dir.mkdirs()) {
                throw new IllegalStateException("创建上传目录失败: " + dir.getAbsolutePath());
            }
            java.io.File target = new java.io.File(dir, fileName);
            java.nio.file.Files.write(target.toPath(), bytes);
            String base = StringUtils.isBlank(domainName)
                    ? "http://127.0.0.1:9999/article/uploads" : domainName;
            if (base.endsWith("/")) {
                base = base.substring(0, base.length() - 1);
            }
            return base + "/" + fileName;
        } catch (Exception e) {
            throw new IllegalStateException("本地保存图片失败: " + e.getMessage(), e);
        }
    }

    /** 根据配置的 zone 构造上传配置 */
    private Configuration buildConfiguration() {
        Zone z;
        String name = zone == null ? "auto" : zone.trim();
        switch (name) {
            case "zone0":
                z = Zone.zone0();
                break;
            case "zone1":
                z = Zone.zone1();
                break;
            case "zone2":
                z = Zone.zone2();
                break;
            default:
                z = Zone.autoZone();
        }
        return new Configuration(z);
    }

    public static void main(String[] args) {
        String str = "http://s2tgosti5.hd-bkt.clouddn.com/aea606d1b8874ac78d7a6fe417181f61.jpeg";
        String replace = str.replace("http://s2tgosti5.hd-bkt.clouddn.com/", "");

        System.out.println("replace = " + replace);
    }

    /**
     * 将本地文件上传七牛云
     *
     * @param filePath --
     * @param fileName --
     */
    public void upload2Qiniu(String filePath, String fileName) {
        if (localMode()) {
            try {
                saveLocal(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(filePath)), fileName);
            } catch (Exception e) {
                throw new IllegalStateException("本地保存图片失败: " + e.getMessage(), e);
            }
            return;
        }
        //构造一个带指定Zone对象的配置类
        Configuration cfg = this.buildConfiguration();
        UploadManager uploadManager = new UploadManager(cfg);
        Auth auth = Auth.create(accessKey, secretKey);
        String upToken = auth.uploadToken(bucket);
        try {
            Response response = uploadManager.put(filePath, fileName, upToken);
            //解析上传成功的结果
            DefaultPutRet putRet =
                    new Gson().fromJson(response.bodyString(), DefaultPutRet.class);
        } catch (Exception ex) {
            // 七牛不可用（未配置/网络不通）时降级保存到本地，保证发布流程不中断
            if (fallbackLocal) {
                UPLOAD_LOG.warn("七牛上传失败，降级保存到本地: {}", bodyOf(ex));
                try { saveLocal(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(filePath)), fileName); } catch (Exception ignore) { }
                return;
            }
            throw new IllegalStateException("七牛上传失败: " + bodyOf(ex), ex);
        }
    }

    /**
     * 字节数组方式上传七牛云
     */
    public void upload2Qiniu(byte[] bytes, String fileName) {
        if (localMode()) {
            saveLocal(bytes, fileName);
            return;
        }
        //构造一个带指定Zone对象的配置类
        Configuration cfg = this.buildConfiguration();
        //...其他参数参考类注释
        UploadManager uploadManager = new UploadManager(cfg);
        //默认不指定key的情况下，以文件内容的hash值作为文件名
        String key = fileName;
        Auth auth = Auth.create(accessKey, secretKey);
        String upToken = auth.uploadToken(bucket);
        try {
            Response response = uploadManager.put(bytes, key, upToken);
            //解析上传成功的结果
            DefaultPutRet putRet =
                    new Gson().fromJson(response.bodyString(), DefaultPutRet.class);
            System.out.println(putRet.key);
            System.out.println(putRet.hash);
        } catch (Exception ex) {
            // 七牛不可用（未配置/网络不通）时降级保存到本地，保证发布流程不中断
            if (fallbackLocal) {
                UPLOAD_LOG.warn("七牛上传失败，降级保存到本地: {}", bodyOf(ex));
                saveLocal(bytes, fileName);
                return;
            }
            // 不要把错误吞掉：调用方要能知道上传失败，否则会返回一个不存在的图片地址
            throw new IllegalStateException("七牛上传失败: " + bodyOf(ex), ex);
        }
    }

    /** 通用异常文本 */
    private static String bodyOf(Exception ex) {
        if (ex instanceof QiniuException) {
            return bodyOf((QiniuException) ex);
        }
        return ex.getClass().getSimpleName() + ": " + ex.getMessage();
    }

    /** 把 QiniuException 的响应体拿出来，方便定位 region / token / 权限问题 */
    private static String bodyOf(QiniuException ex) {
        try {
            return ex.response == null ? ex.getMessage() : ex.response.bodyString();
        } catch (Exception e) {
            return String.valueOf(ex.code());
        }
    }

    /**
     * 删除文件
     */
    public void deleteFileFromQiniu(String fileName) {
        //构造一个带指定Zone对象的配置类
        Configuration cfg = this.buildConfiguration();
        String key = fileName;
        Auth auth = Auth.create(accessKey, secretKey);
        BucketManager bucketManager = new BucketManager(auth, cfg);
        try {
            bucketManager.delete(bucket, key);
        } catch (QiniuException ex) {
            //如果遇到异常，说明删除失败
            System.err.println(ex.code());
            System.err.println(ex.response.toString());
        }
    }

    /**
     * 以base64上传文件
     *
     * @param saveFolder
     * @param fileName
     * @param base64ImgContent
     * @return
     */
    public String uploadImgByBase64(String saveFolder, String fileName, String base64ImgContent) {
        if (StringUtils.isEmpty(fileName) || StringUtils.isEmpty(base64ImgContent)) {
            return null;
        }
        try {
            Matcher matcher = Pattern.compile("^data.(.*?);base64,").matcher(base64ImgContent);
            if (matcher.find()) {
                base64ImgContent = base64ImgContent.replace(matcher.group(), "");
            }

            byte[] bytes = Base64Utils.decodeFromString(base64ImgContent);

            this.upload2Qiniu(bytes, fileName);

            return saveFolder;

        } catch (Exception e) {
            e.printStackTrace();
            return null;
        }
    }

    public String md5Save2Qiniu(String coverUrl) {
        // //通过判断字符串 是否以 http开头 , 如果是 以http 开头 是文件更新  如果不是 则是文件的上传
        if (!coverUrl.startsWith("http")) {
            //网上抄写的 一个 工具类 把base64字符串 转换成 多功能文件
            MultipartFile multipartFile = Base64DecodeMultipartFile.base64Convert(coverUrl);

            //文件上传到七牛云
            //2 组装上传图片的名称
            String filename = multipartFile.getOriginalFilename();

            //得到文件的后缀名
            String extensionName = org.springframework.util.StringUtils.getFilenameExtension(filename);
            //前缀名称
            String preName = UUID.randomUUID().toString().replace("-", "") + ".";
            //完整名称
            String fullName = preName + extensionName;

            //3 调用工具类进行文件上传
            try {
                this.upload2Qiniu(multipartFile.getBytes(), fullName);
            } catch (Exception e) {
                throw new IllegalStateException("七牛上传失败: " + e.getMessage(), e);
            }
            return fullName;
        } else {
            return coverUrl.replace(domainName, "");
        }
    }

}
