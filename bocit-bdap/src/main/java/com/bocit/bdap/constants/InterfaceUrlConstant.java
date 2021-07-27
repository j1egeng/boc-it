package com.bocit.bdap.constants;


import lombok.Getter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
@Getter
public class InterfaceUrlConstant {

    @Value("${interface.url}")
    private  String filePath;


}
