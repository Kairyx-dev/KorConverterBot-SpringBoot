package org.specter.converter.adapter.bot.configuration;

import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.JDABuilder;
import net.dv8tion.jda.api.OnlineStatus;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.Commands;
import net.dv8tion.jda.api.requests.GatewayIntent;
import net.dv8tion.jda.api.requests.restaction.CommandListUpdateAction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.specter.converter.adapter.bot.entity.BotCommand;
import org.specter.converter.adapter.bot.listener.CommandListener;
import org.specter.converter.adapter.bot.listener.MessageListener;
import org.specter.converter.adapter.bot.properties.BotProperties;
import org.specter.converter.application.port.input.AddIgnoreUserUseCase;
import org.specter.converter.application.port.input.CheckIgnoreUserUseCase;
import org.specter.converter.application.port.input.ConvertMessageUseCase;
import org.specter.converter.application.port.input.RemoveIgnoreUserUseCase;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.info.BuildProperties;
import org.springframework.context.annotation.Bean;

/// Discord JDA 클라이언트와 인바운드 이벤트 리스너 빈을 조립하는 모듈 전용 `@AutoConfiguration` 클래스.
///
/// ## 조립 및 격리 계약
/// - `@ComponentScan` 대신 `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`를 통해
///   자동 등록되며, [BotProperties] 바인딩을 활성화한다.
/// - 리스너 조립 시 `:application`의 Input Port(`*UseCase`) 빈만 주입받아
///   `:domain`·`:adapter-persistence`와 격리된 인바운드 경계를 유지한다.
/// - JDA 생성·Gateway Intent 활성화(`DIRECT_MESSAGES`, `MESSAGE_CONTENT`)·슬래시 명령 등록 등
///   Discord SDK 초기화 로직을 이 어댑터 모듈 내부에 캡슐화한다.
@AutoConfiguration
@EnableConfigurationProperties(BotProperties.class)
public class BotAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(BotAutoConfiguration.class);

    /// 채널 메시지 영타→한글 변환 인바운드 리스너 빈을 등록한다.
    ///
    /// @param convertMessageUseCase  메시지 변환 UseCase 프록시
    /// @param checkIgnoreUserUseCase 변환 제외 사용자 조회 UseCase 프록시
    /// @return [MessageListener] 빈
    @Bean
    public MessageListener messageListener(
            ConvertMessageUseCase convertMessageUseCase, CheckIgnoreUserUseCase checkIgnoreUserUseCase) {
        return new MessageListener(convertMessageUseCase, checkIgnoreUserUseCase);
    }

    /// 슬래시 명령 처리 인바운드 리스너 빈을 등록한다.
    ///
    /// @param addIgnoreUserUseCase    변환 제외 사용자 등록 UseCase 프록시
    /// @param removeIgnoreUserUseCase 변환 제외 사용자 해제 UseCase 프록시
    /// @param buildProperties         `/version` 응답에 사용할 빌드 메타데이터
    /// @return [CommandListener] 빈
    @Bean
    public CommandListener commandListener(
            AddIgnoreUserUseCase addIgnoreUserUseCase,
            RemoveIgnoreUserUseCase removeIgnoreUserUseCase,
            BuildProperties buildProperties) {
        return new CommandListener(addIgnoreUserUseCase, removeIgnoreUserUseCase, buildProperties);
    }

    /// 검증된 봇 토큰으로 [JDA] 클라이언트를 초기화하고 리스너와 슬래시 명령을 등록한다.
    ///
    /// @param botProperties   Discord 봇 인증 토큰 설정 프로퍼티
    /// @param messageListener 메시지 변환 리스너
    /// @param commandListener 슬래시 명령 리스너
    /// @return 초기화된 [JDA] 인스턴스
    @Bean
    public JDA jda(BotProperties botProperties, MessageListener messageListener, CommandListener commandListener) {
        log.info("build new jda instance");
        JDA jda = JDABuilder.createDefault(botProperties.token())
                .enableIntents(GatewayIntent.DIRECT_MESSAGES)
                .enableIntents(GatewayIntent.MESSAGE_CONTENT)
                .build();

        jda.getPresence().setStatus(OnlineStatus.ONLINE);
        jda.addEventListener(messageListener);
        jda.addEventListener(commandListener);

        CommandListUpdateAction commandUpdateAction = jda.updateCommands();

        commandUpdateAction
                .addCommands(
                        Commands.slash(BotCommand.ECO_TEST.getCommand(), BotCommand.ECO_TEST.getDescription())
                                .addOption(OptionType.STRING, "content", "봇이 따라할 대사입니다."),
                        Commands.slash(BotCommand.ECO_VERSION.getCommand(), BotCommand.ECO_VERSION.getDescription()),
                        Commands.slash(BotCommand.IGNORE_ME.getCommand(), BotCommand.IGNORE_ME.getDescription()),
                        Commands.slash(BotCommand.UN_IGNORE_ME.getCommand(), BotCommand.UN_IGNORE_ME.getDescription()))
                .queue();

        return jda;
    }
}
