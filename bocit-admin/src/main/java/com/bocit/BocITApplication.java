package com.bocit;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.ComponentScan;

/**
 * 启动程序
 * 
 */
@SpringBootApplication(exclude = { DataSourceAutoConfiguration.class })
@MapperScan("com.bocit.*.mapper")
@ComponentScan
@EnableConfigurationProperties
@EnableFeignClients
public class BocITApplication
{
    public static void main(String[] args)
    {
        // System.setProperty("spring.devtools.restart.enabled", "false");
        SpringApplication.run(BocITApplication.class, args);
        System.out.println("(♥◠‿◠)ﾉﾞ  启动成功   ლ(´ڡ`ლ)ﾞ  \n" +
				 "* ┏┓　　　┏┓         \n" +
				 "* ┏┛┻━━━┛┻┓        \n" +
				 "* ┃　　　　　　　┃      \n" +
				 "* ┃　　　━　　　┃      \n" +
				 "* ┃　┳┛　┗┳　┃        \n" +
				 "* ┃　　　　　　　┃       \n" +
				 "* ┃　　　┻　　　┃       \n" +
				 "* ┃　　　　　　　┃       \n" +
				 "* ┗━┓　　　┏━┛        \n" +
			     "*   ┃　　　┃神兽保佑             \n" +
			     "*   ┃　　　┃代码无BUG！    \n" +
			     "* 　┃　　　┗━━━┓      \n" +
			     "* 　┃　　　　　　┣┓    \n" +
			     "* 　┃　　　　　　┏┛    \n" +
			     "* 　┗┓┓┏━┳┓ ┏┛       \n" +
			     "* 　 ┃┫┫　┃┫┫        \n" +
			     "* 　 ┗┻┛　┗┻┛");
    }
}