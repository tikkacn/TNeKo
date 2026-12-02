package libcore

import (
	"context"
	"crypto/tls"
	"errors"
	"fmt"
	"io"
	"libcore/device"
	"log"
	"net"
	"net/http"
	"net/http/httptrace"
	"runtime"
	"runtime/debug"
	"strings"
	"sync"
	"time"

	"github.com/matsuridayo/libneko/protect_server"
	"github.com/sagernet/sing-box/boxapi"
	"github.com/sagernet/sing-box/experimental/libbox/platform"
	"github.com/sagernet/sing-box/protocol/group"

	box "github.com/sagernet/sing-box"
	"github.com/sagernet/sing-box/common/conntrack"
	"github.com/sagernet/sing-box/common/dialer"
	"github.com/sagernet/sing-box/constant"
	"github.com/sagernet/sing-box/option"
	"github.com/sagernet/sing/common/metadata"
	"github.com/sagernet/sing/service"
	"github.com/sagernet/sing/service/pause"
)

func init() {
	dialer.DoNotSelectInterface = true
}

var mainInstance *BoxInstance

func VersionBox() string {
	version := []string{
		"sing-box: " + constant.Version,
		runtime.Version() + "@" + runtime.GOOS + "/" + runtime.GOARCH,
	}

	var tags string
	debugInfo, loaded := debug.ReadBuildInfo()
	if loaded {
		for _, setting := range debugInfo.Settings {
			switch setting.Key {
			case "-tags":
				tags = setting.Value
			}
		}
	}

	if tags != "" {
		version = append(version, tags)
	}

	return strings.Join(version, "\n")
}

func ResetAllConnections(system bool) {
	if system {
		conntrack.Close()
		log.Println("Reset system connections done")
	} else {
		log.Println("TODO: Reset user connections")
	}
}

type BoxInstance struct {
	access sync.Mutex

	*box.Box
	cancel context.CancelFunc
	state  int

	v2api        *boxapi.SbV2rayServer
	selector     *group.Selector
	pauseManager pause.Manager
}

func NewSingBoxInstance(config string, localTransport LocalDNSTransport) (b *BoxInstance, err error) {
	defer device.DeferPanicToError("NewSingBoxInstance", func(err_ error) { err = err_ })

	// create box context
	ctx, cancel := context.WithCancel(context.Background())
	ctx = box.Context(ctx,
		nekoboxAndroidInboundRegistry(), nekoboxAndroidOutboundRegistry(), nekoboxAndroidEndpointRegistry(),
		nekoboxAndroidDNSTransportRegistry(localTransport), nekoboxAndroidServiceRegistry(),
	)
	ctx = service.ContextWithDefaultRegistry(ctx)
	service.MustRegister[platform.Interface](ctx, boxPlatformInterfaceInstance)

	// parse options
	var options option.Options
	err = options.UnmarshalJSONContext(ctx, []byte(config))
	if err != nil {
		return nil, fmt.Errorf("decode config: %v", err)
	}

	// create box
	instance, err := box.New(box.Options{
		Options:           options,
		Context:           ctx,
		PlatformLogWriter: boxPlatformLogWriter,
	})
	if err != nil {
		cancel()
		return nil, fmt.Errorf("create service: %v", err)
	}

	b = &BoxInstance{
		Box:          instance,
		cancel:       cancel,
		pauseManager: service.FromContext[pause.Manager](ctx),
	}

	// selector
	if proxy, ok := b.Outbound().Outbound("proxy"); ok {
		if selector, ok := proxy.(*group.Selector); ok {
			b.selector = selector
		}
	}

	return b, nil
}

func (b *BoxInstance) Start() (err error) {
	b.access.Lock()
	defer b.access.Unlock()

	defer device.DeferPanicToError("box.Start", func(err_ error) { err = err_ })

	if b.state == 0 {
		b.state = 1
		return b.Box.Start()
	}
	return errors.New("already started")
}

func (b *BoxInstance) Close() (err error) {
	b.access.Lock()
	defer b.access.Unlock()

	defer device.DeferPanicToError("box.Close", func(err_ error) { err = err_ })

	// no double close
	if b.state == 2 {
		return nil
	}
	b.state = 2

	// clear main instance
	if mainInstance == b {
		mainInstance = nil
		goServeProtect(false)
	}

	// close box
	if b.cancel != nil {
		b.cancel()
	}
	if b.Box != nil {
		b.Box.Close()
	}

	return nil
}

func (b *BoxInstance) Sleep() {
	if b.pauseManager != nil {
		b.pauseManager.DevicePause()
	}
	// _ = b.Box.Router().ResetNetwork()
}

func (b *BoxInstance) Wake() {
	if b.pauseManager != nil {
		b.pauseManager.DeviceWake()
	}
}

func (b *BoxInstance) SetAsMain() {
	mainInstance = b
	goServeProtect(true)
}

func (b *BoxInstance) SetV2rayStats(outbounds string) {
	b.access.Lock()
	defer b.access.Unlock()
	if b.v2api != nil {
		log.Println("duplicate call of SetV2rayStats")
		return
	}
	b.v2api = boxapi.NewSbV2rayServer(option.V2RayStatsServiceOptions{
		Enabled:   true,
		Outbounds: strings.Split(outbounds, "\n"),
	})
	b.Box.Router().AppendTracker(b.v2api.StatsService())
}

func (b *BoxInstance) QueryStats(tag, direct string) int64 {
	if b.v2api == nil {
		return 0
	}
	return b.v2api.QueryStats(fmt.Sprintf("outbound>>>%s>>>traffic>>>%s", tag, direct))
}

func (b *BoxInstance) SelectOutbound(tag string) bool {
	if b.selector != nil {
		return b.selector.SelectOutbound(tag)
	}
	return false
}

func UrlTest(i *BoxInstance, link string, timeout int32) (latency int32, err error) {
	defer device.DeferPanicToError("box.UrlTest", func(err_ error) { err = err_ })

	link = strings.TrimSpace(link)
	if link == "" {
		link = "https://www.gstatic.com/generate_204"
	}
	if timeout <= 0 {
		timeout = 5000
	}

	target := i
	if target == nil {
		target = mainInstance
	}

	var rawBox *box.Box
	if target != nil {
		rawBox = target.Box
	}

	return doBoxUrlTest(rawBox, link, time.Duration(timeout)*time.Millisecond)
}

func doBoxUrlTest(rawBox *box.Box, link string, budget time.Duration) (int32, error) {
	rtt, dialOK, err := probeUrlWithWarmRtt(rawBox, link, budget)
	if err == nil {
		return clampLatencyMs(rtt), nil
	}

	// Only try a fallback 204 endpoint when the proxy dial itself succeeded
	// (e.g., target endpoint blocked/rate-limited/HTTP 403/5xx/EOF), so dead nodes fail fast.
	if dialOK {
		fallback := fallbackTestUrl(link)
		if fallback != "" && !strings.EqualFold(fallback, link) {
			fbBudget := budget
			if fbBudget > 4*time.Second {
				fbBudget = 4 * time.Second
			}
			if fbRtt, _, fbErr := probeUrlWithWarmRtt(rawBox, fallback, fbBudget); fbErr == nil {
				return clampLatencyMs(fbRtt), nil
			}
		}
	}

	return 0, err
}

func fallbackTestUrl(primary string) string {
	lower := strings.ToLower(primary)
	if strings.Contains(lower, "gstatic.com") {
		return "https://cp.cloudflare.com/generate_204"
	}
	return "https://www.gstatic.com/generate_204"
}

func clampLatencyMs(d time.Duration) int32 {
	ms := d.Milliseconds()
	if ms < 1 {
		return 1
	}
	return int32(ms)
}

func probeUrlWithWarmRtt(rawBox *box.Box, link string, budget time.Duration) (time.Duration, bool, error) {
	var dialMu sync.Mutex
	dialSucceeded := false

	transport := &http.Transport{
		TLSHandshakeTimeout:   budget,
		ResponseHeaderTimeout: budget,
		ExpectContinueTimeout: time.Second,
		DisableCompression:    true,
		MaxIdleConns:          2,
		MaxIdleConnsPerHost:   2,
		IdleConnTimeout:       10 * time.Second,
	}

	if rawBox != nil {
		outTag := ""
		if _, ok := rawBox.Outbound().Outbound("proxy"); ok {
			outTag = "proxy"
		} else if def := rawBox.Outbound().Default(); def != nil {
			outTag = def.Tag()
		}
		transport.DialContext = func(ctx context.Context, network, addr string) (net.Conn, error) {
			conn, err := dialer.NewDetour(rawBox.Outbound(), outTag, true).DialContext(ctx, network, metadata.ParseSocksaddr(addr))
			if err == nil {
				dialMu.Lock()
				dialSucceeded = true
				dialMu.Unlock()
			}
			return conn, err
		}
	} else {
		baseDialer := &net.Dialer{Timeout: budget}
		transport.DialContext = func(ctx context.Context, network, addr string) (net.Conn, error) {
			conn, err := baseDialer.DialContext(ctx, network, addr)
			if err == nil {
				dialMu.Lock()
				dialSucceeded = true
				dialMu.Unlock()
			}
			return conn, err
		}
	}
	defer transport.CloseIdleConnections()

	client := &http.Client{
		Transport: transport,
		CheckRedirect: func(req *http.Request, via []*http.Request) error {
			return http.ErrUseLastResponse
		},
	}

	deadline := time.Now().Add(budget)
	ctx1, cancel1 := context.WithDeadline(context.Background(), deadline)
	defer cancel1()

	rtt1, err := singleHttpProbe(ctx1, client, link)
	dialMu.Lock()
	okDial := dialSucceeded
	dialMu.Unlock()
	if err != nil {
		return 0, okDial, err
	}

	// Opportunistic warm keep-alive 2nd probe for pure 1-RTT latency;
	// never fail the overall test if the 2nd probe hits EOF or budget expiry.
	remaining := time.Until(deadline)
	if remaining >= 800*time.Millisecond {
		warmBudget := remaining
		if warmBudget > 2500*time.Millisecond {
			warmBudget = 2500 * time.Millisecond
		}
		ctx2, cancel2 := context.WithTimeout(context.Background(), warmBudget)
		defer cancel2()
		if rtt2, err2 := singleHttpProbe(ctx2, client, link); err2 == nil && rtt2 > 0 {
			return rtt2, true, nil
		}
	}

	return rtt1, true, nil
}

func singleHttpProbe(ctx context.Context, client *http.Client, link string) (time.Duration, error) {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, link, nil)
	if err != nil {
		return 0, err
	}
	req.Header.Set("User-Agent", "TNeKo/Android")
	req.Header.Set("Cache-Control", "no-cache")

	var (
		mu          sync.Mutex
		wroteAt     time.Time
		firstByteAt time.Time
		tlsDoneAt   time.Time
	)

	trace := &httptrace.ClientTrace{
		TLSHandshakeDone: func(_ tls.ConnectionState, err error) {
			if err == nil {
				mu.Lock()
				tlsDoneAt = time.Now()
				mu.Unlock()
			}
		},
		WroteHeaders: func() {
			mu.Lock()
			wroteAt = time.Now()
			mu.Unlock()
		},
		GotFirstResponseByte: func() {
			mu.Lock()
			if firstByteAt.IsZero() {
				firstByteAt = time.Now()
			}
			mu.Unlock()
		},
	}
	req = req.WithContext(httptrace.WithClientTrace(req.Context(), trace))

	reqStart := time.Now()
	resp, err := client.Do(req)
	if err != nil {
		return 0, err
	}
	// Drain small response bodies so HTTP/1.1 keep-alive connections can be reused cleanly
	_, _ = io.Copy(io.Discard, io.LimitReader(resp.Body, 4096))
	_ = resp.Body.Close()

	if resp.StatusCode >= 400 {
		return 0, fmt.Errorf("HTTP %d", resp.StatusCode)
	}

	endAt := time.Now()
	mu.Lock()
	defer mu.Unlock()

	if !firstByteAt.IsZero() {
		endAt = firstByteAt
	}
	startAt := reqStart
	if !wroteAt.IsZero() && endAt.After(wroteAt) {
		startAt = wroteAt
	} else if !tlsDoneAt.IsZero() && endAt.After(tlsDoneAt) {
		startAt = tlsDoneAt
	}

	elapsed := endAt.Sub(startAt)
	if elapsed <= 0 {
		elapsed = time.Since(reqStart)
	}
	return elapsed, nil
}

var protectCloser io.Closer

func goServeProtect(start bool) {
	if protectCloser != nil {
		protectCloser.Close()
		protectCloser = nil
	}
	if start {
		protectCloser = protect_server.ServeProtect("protect_path", false, 0, func(fd int) {
			intfBox.AutoDetectInterfaceControl(int32(fd))
		})
	}
}
