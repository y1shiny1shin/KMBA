package com.kmba.arthas;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.kmba.tunnel.ArthasWsWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.kmba.Utils.Dict.getTomcatSiteCnt;

/**
 * 参考文章，感恩的心感谢有你
 * https://m0d9.me/2020/09/27/Java%E5%86%85%E5%AD%98shell%EF%BC%9Aservlet/
 * https://drun1baby.top/2022/09/04/Java%E5%86%85%E5%AD%98%E9%A9%AC%E7%B3%BB%E5%88%97-05-Tomcat-%E4%B9%8B-Servlet-%E5%9E%8B%E5%86%85%E5%AD%98%E9%A9%AC/
 * https://su18.org/post/memory-shell/
 */

/**
 * TODO
 * ~~优化一下Servlet-list的逻辑~~
 * 还要优化:(
 */

@RestController
@RequestMapping("/servlet")
public class Servlet {
//    String listServletByVmtool = "vmtool -l -1 --action getInstances --className org.apache.catalina.core.StandardContext --express 'instances[].servletMappings";
    /**
     * list：用公开的 findServletMappings()（6~11 都有，返回 URL pattern），
     * 再通过 findChildren()/Wrapper.findMappings() 反查对应的 servlet class。
     */
    String listServletByVmtool = "vmtool -l -1 --action getInstances --className org.apache.catalina.core.StandardContext --express '#ctx=instances[%s],#ctx.findServletMappings().{#p=#this,#ws=#ctx.findChildren().{? #this.findMappings().{? #this.equals(#p)}.size>0},(#ws.size==0)?(null):(#p+\":\"+((#ws[0].getServlet()!=null)?#ws[0].getServlet().getClass().getName():#ws[0].getName()))}'";
    /**
     * unload：removeServletMapping() 6~11 都有，但 6/7 只更新 StandardContext.mapper（不是路由 Mapper），
     * 8.0+ 走 removeServletMapping 事件链由 MapperListener 精确删路由表。
     * 版本判断：StandardService.getMapper() 是否存在（8.0+）+ Mapper.removeWrapper 参数个数（3=6/7，4=8.0+）。
     * 6/7 额外用 Connector.getMapper() 的 3 参 removeWrapper 清路由表。
     */
    String unloadServletByVmtool = "vmtool -l -1 --action getInstances --className org.apache.catalina.core.StandardContext --express '#ctx=instances[%s],#u=\"%s\",#svc=#ctx.parent.parent.service,#hasSvcMapper=#svc.getClass().getMethods().{? #this.getName().equals(\"getMapper\")}.size>0,#m=(#hasSvcMapper)?(#svc.getMapper()):(#svc.findConnectors().{? #this.getProtocol().contains(\"HTTP\")}[0].getMapper()),#has4=#m.getClass().getMethods().{? #this.getName().equals(\"removeWrapper\") and #this.getParameterTypes().length==4}.size>0,#ctx.removeServletMapping(#u),#has4?(\"done\"):(#m.removeWrapper(#ctx.parent.name,#ctx.path,#u),\"done\")'";
    Logger logger = LoggerFactory.getLogger(this.getClass().getName());
    @RequestMapping("/list")
    public JSONArray list(){
        JSONArray jsonArray = new JSONArray();
        try {

            ArthasWsWrapper wrapper = ArthasWsWrapper.getWrapper();
            int tomcatSiteCnt = getTomcatSiteCnt();
            for (int i = 0; i < tomcatSiteCnt; i++) {
                String listServletByVmtool0 = String.format(listServletByVmtool, i);

                List<String> result = wrapper.runCmd(listServletByVmtool0);
                if (!(result.isEmpty() || result == null)){
                    for (String result0: result) {
                        // 正则
//                        String regex = "@String\\[(.*?)\\]:@String\\[(.*?)\\]";
//                        @String[/injectListener:com.InjectListener]
                        String regex = "@String\\[(.*?):(.*?)\\]";
                        Pattern pattern = Pattern.compile(regex);
                        Matcher matcher = pattern.matcher(result0);

                        while (matcher.find()) {
                            // 第一个捕获组：URL ---pattern
                            String url = matcher.group(1);
                            // 第二个捕获组：类名
                            String className = matcher.group(2);

                            // 放入结果集
                            JSONObject jsonObject = new JSONObject();
                            jsonObject.put(url, className);
                            if (!jsonArray.contains(jsonObject)){
                                jsonArray.add(jsonObject);
                            }
                        }
                    }
                }
            }
            logger.info("/servlet/list: {}", jsonArray);
            return jsonArray;
        } catch (Exception e) {
            logger.error(e.getMessage());
            return new JSONArray();
        }
    }

    @RequestMapping("/unload")
    public String unload(@RequestParam String urlPath){
        try {
            ArthasWsWrapper wrapper = ArthasWsWrapper.getWrapper();
            int tomcatSiteCnt = getTomcatSiteCnt();
            int failCnt = 0;
            for (int i = 0; i < tomcatSiteCnt; i++) {
                String cmd = String.format(unloadServletByVmtool, i ,urlPath);

                List<String> result = wrapper.runCmd(cmd);
                String resultStr = String.join("" ,result);
                logger.info("/servlet/unload: {}" ,resultStr);
                if (resultStr.contains("Failed to execute ognl")){
                    logger.error(resultStr);
                    failCnt++;
                }
            }
            if (failCnt == tomcatSiteCnt) {
                return "OGNL execute failed";
            }

        } catch (Exception e) {
            logger.error(e.getMessage());
            return "failed";
        }
        return "success";
    }
}
